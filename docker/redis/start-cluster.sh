#!/bin/sh
set -eu

ports="6379 6380 6381"

# 三个节点都完成槽位同步后，宿主机客户端才能从任意入口发现完整拓扑。
healthy() {
    for port in $ports; do
        [ "$(redis-cli -p "$port" ping)" = PONG ] || return 1
        redis-cli -p "$port" cluster info | tr -d '\r' | awk '
            /^(cluster_state:ok|cluster_slots_assigned:16384|cluster_slots_ok:16384|cluster_slots_pfail:0|cluster_slots_fail:0|cluster_known_nodes:3|cluster_size:3)$/ { n++ }
            END { exit n != 7 }' || return 1
    done
}

if [ "${1:-}" = health ]; then
    healthy
    exit 0
fi

# Redis 启动时就会创建 nodes.conf，必须提前区分空目录和已有集群。
existing=0
for port in $ports; do
    dir=/data/$port
    mkdir -p "$dir"
    if [ -s "$dir/nodes.conf" ] && [ -s "$dir/appendonlydir/appendonly.aof.manifest" ]; then
        existing=$((existing + 1))
    elif [ -n "$(ls -A "$dir")" ]; then
        echo "Redis 节点 $port 的集群配置或 AOF 不完整，请检查数据目录" >&2
        exit 1
    fi
done
if [ "$existing" != 0 ] && [ "$existing" != 3 ]; then
    echo "Redis 集群缺少节点数据，请恢复同一集群的三个目录" >&2
    exit 1
fi

pids=""
shutdown() {
    trap - TERM INT EXIT
    for pid in $pids; do
        kill -TERM "$pid" 2>/dev/null || true
    done
    wait
}
trap shutdown EXIT
trap 'exit 0' TERM INT

# 复用官方入口降权，每个节点只管理自己的数据目录。
for port in $ports; do
    (
        cd "/data/$port"
        exec docker-entrypoint.sh redis-server --port "$port" --appendonly yes \
            --cluster-enabled yes --cluster-announce-ip 127.0.0.1 \
            --cluster-config-file nodes.conf --protected-mode no
    ) &
    pids="$pids $!"
done

if [ "$existing" = 0 ]; then
    for port in $ports; do
        timeout 15 sh -c 'until [ "$(redis-cli -p "$1" ping 2>/dev/null)" = PONG ]; do sleep 1; done' sh "$port" ||
            { echo "Redis 节点 $port 启动超时" >&2; exit 1; }
    done
    timeout 30 redis-cli --cluster create 127.0.0.1:6379 127.0.0.1:6380 127.0.0.1:6381 \
        --cluster-replicas 0 --cluster-yes || { echo "Redis 建群失败或超时" >&2; exit 1; }
fi

for attempt in $(seq 1 30); do
    if timeout 3 sh "$0" health; then
        echo "Redis Cluster 已就绪"
        while :; do
            for pid in $pids; do
                if ! kill -0 "$pid" 2>/dev/null; then
                    echo "Redis 节点意外退出，正在停止其余节点" >&2
                    exit 1
                fi
            done
            sleep 1
        done
    fi
    sleep 1
done
echo "Redis Cluster 恢复超时，请检查节点日志和槽位分配" >&2
exit 1
