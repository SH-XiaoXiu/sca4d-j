#!/usr/bin/env bash
# 把公共模块基线同步到具体应用。说明见 docs/tutorials/scaffold-sync.md。
#
# 用法（在具体应用仓库内运行，配置读取仓库根目录的 .sca4dj-sync）：
#   sca4dj-sync.sh check [提交号]    只读，检查公共路径是否与基线一致
#   sca4dj-sync.sh sync              按 track 把公共模块的新提交应用为补丁并暂存
#   sca4dj-sync.sh pick <提交号>     只应用公共模块的一个提交
#   sca4dj-sync.sh baseline [提交号]  一次性把公共路径整体对齐到指定提交
#   sca4dj-sync.sh export [文件]     把本地公共路径相对基线的差异导出为补丁
#
# 所有命令都不创建提交；sync、pick、baseline 只暂存，并打印需要写入提交信息的 trailer。

set -euo pipefail

die() {
  printf 'sca4dj-sync: %s\n' "$1" >&2
  exit 1
}

warn() {
  printf 'sca4dj-sync: %s\n' "$1" >&2
}

cd "$(git rev-parse --show-toplevel)"

config=${SCA4DJ_SYNC_CONFIG:-.sca4dj-sync}
[[ -f $config ]] || die "找不到配置文件 ${config}。"

prefix=''
remote=sca4dj
branch=dev
track=dev
exclude=''
keep=''
pending=''
# shellcheck disable=SC1090
source "$config"
prefix=${prefix%/}
# 环境变量优先于配置文件，便于临时指向其他远端或分支。
remote=${SCA4DJ_REMOTE:-$remote}
branch=${SCA4DJ_BRANCH:-$branch}

case $track in
  dev | fixes | frozen) ;;
  *) die "track 只能是 dev、fixes 或 frozen，当前是 ${track}。" ;;
esac

source_ref="refs/remotes/${remote}/${branch}"
PS=()
patch=''
trap 'rm -f "${patch:-}"' EXIT

ensure_clean() {
  [[ -z $(git status --porcelain=v1 --untracked-files=all) ]] ||
    die '工作树必须干净；请先处理当前修改。'
}

ensure_source() {
  git show-ref --verify --quiet "$source_ref" ||
    die "找不到 ${source_ref}；请先执行 git fetch ${remote} ${branch}。"
}

# 读取 $1 提交中的 sca4dj-sync.paths，加上本项目的 exclude 和 keep，生成 PS 路径过滤。
load_pathspec() {
  local path list
  list=$(git show "$1:sca4dj-sync.paths" 2>/dev/null) ||
    die "${1:0:9} 中没有 sca4dj-sync.paths，无法确定公共路径。"
  PS=()
  while read -r path; do
    [[ -n $path ]] && PS+=("$path")
  done < <(printf '%s\n' "$list" | sed 's/#.*//' | awk 'NF { print $1 }')
  ((${#PS[@]} > 0)) || die "${1:0:9} 的 sca4dj-sync.paths 没有任何路径。"
  for path in $exclude $keep; do
    PS+=(":(exclude)${path}")
  done
}

local_tree() {
  git rev-parse --verify "HEAD:${prefix}"
}

# 从 HEAD 的第一父链读取同步状态：
#   BASE      最近一次记录的基线提交
#   SCANNED   已经检查到的公共模块提交，没有记录时等于基线
#   APPLIES   基线之后应用过的单个提交，从旧到新
BASE=''
SCANNED=''
APPLIES=()
read_state() {
  local commit line base apply scanned
  local -a found=()
  BASE=''
  SCANNED=''
  APPLIES=()
  for commit in $(git rev-list --first-parent HEAD); do
    line=$(git show -s \
      --format='%(trailers:key=Sca4d-J-Base,valueonly,separator=%x2c)%x1f%(trailers:key=Sca4d-J-Apply,valueonly,separator=%x2c)%x1f%(trailers:key=Sca4d-J-Scanned,valueonly,separator=%x2c)' \
      "$commit")
    IFS=$'\x1f' read -r base apply scanned <<<"$line"
    if [[ -n $base ]]; then
      if [[ -z $BASE ]]; then
        BASE=$base
      elif [[ $base != "$BASE" ]]; then
        break
      fi
    elif [[ -z $BASE ]]; then
      continue
    fi
    [[ -z $SCANNED && -n $scanned ]] && SCANNED=$scanned
    if [[ -n $apply ]]; then
      IFS=',' read -r -a items <<<"$apply"
      found=("${items[@]}" "${found[@]}")
    fi
  done
  [[ -n $BASE ]] || return 1
  [[ -n $SCANNED ]] || SCANNED=$BASE
  APPLIES=("${found[@]}")
}

# 在基线上依次应用 APPLIES，输出重建出的树；无法干净重建时输出空。
expected_tree() {
  local base=$1
  if ((${#APPLIES[@]} == 0)); then
    git rev-parse --verify "${base}^{tree}"
    return
  fi
  (
    index=$(mktemp -u)
    patch=$(mktemp)
    trap 'rm -f "$index" "$patch"' EXIT
    export GIT_INDEX_FILE=$index
    git read-tree "$base"
    for commit in "${APPLIES[@]}"; do
      git diff --binary "${commit}^1" "$commit" -- "${PS[@]}" >"$patch"
      if [[ -s $patch ]]; then
        git apply --3way --cached "$patch" >/dev/null 2>&1
      fi
    done
    git write-tree
  ) 2>/dev/null || true
}

in_pending() {
  local file=$1 path
  for path in $pending; do
    [[ $file == "$path" || $file == "$path"/* ]] && return 0
  done
  return 1
}

# 输出与期望树不一致的公共路径文件，不含 pending 中登记的路径。
drift_files() {
  local expected=$1 file
  while IFS= read -r file; do
    [[ -z $file ]] && continue
    in_pending "$file" || printf '%s\n' "$file"
  done < <(git diff --name-only --no-renames "$expected" "$(local_tree)" -- "${PS[@]}")
}

dirty_files() {
  local file
  while IFS= read -r file; do
    [[ -z $file ]] && continue
    printf '%s\n' "$file"
  done < <(git status --porcelain=v1 --untracked-files=all -- "${prefix:-.}" | awk '{ print $NF }')
}

print_trailers() {
  local base=$1 scanned=$2 target=$3
  shift 3
  printf '\n提交信息需要附带：\n\n'
  printf 'Sca4d-J-Base: %s\n' "$base"
  [[ $scanned != "$base" ]] && printf 'Sca4d-J-Scanned: %s\n' "$scanned"
  local commit
  for commit in "$@"; do
    printf 'Sca4d-J-Apply: %s\n' "$commit"
  done
  printf 'Sca4d-J-Source: %s\n' "$(git show -s --format=%s "$target")"
}

apply_patch() {
  local patch=$1
  if [[ -n $prefix ]]; then
    git apply --3way --index --directory="$prefix" "$patch"
  else
    git apply --3way --index "$patch"
  fi
}

report_keep() {
  local from=$1 to=$2
  [[ -z $keep ]] && return
  local stat
  # shellcheck disable=SC2086
  stat=$(git diff --stat "$from" "$to" -- $keep)
  if [[ -n $stat ]]; then
    printf '\n公共模块在 keep 路径上的变化（需人工决定是否合并，单独提交）：\n%s\n' "$stat"
  fi
}

load_state_or_die() {
  read_state || die '历史中没有基线记录；首次使用请执行 baseline。'
  git cat-file -e "${BASE}^{commit}" 2>/dev/null ||
    die "找不到基线提交 ${BASE}；请先 git fetch ${remote} ${branch}。"
}

do_check() {
  local base expected drift dirty
  load_state_or_die
  base=${1:-$BASE}
  ensure_source
  load_pathspec "${source_ref}"
  expected=$(expected_tree "$base")
  if [[ -z $expected ]]; then
    warn "无法在基线 ${base:0:9} 上重建已应用的提交，只检查未提交的修改。"
  else
    drift=$(drift_files "$expected")
    if [[ -n $drift ]]; then
      printf '%s\n' "$drift" >&2
      die "以上公共路径与基线 ${base:0:9} 不一致。"
    fi
  fi
  dirty=$(dirty_files | while IFS= read -r f; do
    f=${f#"${prefix}/"}
    in_pending "$f" || printf '%s\n' "$f"
  done)
  if [[ -n $dirty ]]; then
    printf '%s\n' "$dirty" >&2
    die '工作树中有未提交的修改，请先提交或还原。'
  fi
  printf 'sca4dj-sync: 公共路径与基线 %s 一致（track=%s）。\n' "${base:0:9}" "$track"
}

do_export() {
  local expected out=${1:-}
  load_state_or_die
  ensure_source
  load_pathspec "${source_ref}"
  expected=$(expected_tree "$BASE")
  [[ -n $expected ]] || die '无法重建基线，不能导出。'
  if [[ -n $out ]]; then
    git diff --binary "$expected" "$(local_tree)" -- "${PS[@]}" >"$out"
    printf 'sca4dj-sync: 已导出到 %s。\n' "$out"
  else
    git diff --binary "$expected" "$(local_tree)" -- "${PS[@]}"
  fi
}

do_baseline() {
  local target
  ensure_clean
  ensure_source
  target=$(git rev-parse --verify "${1:-$source_ref}^{commit}")
  load_pathspec "$target"
  patch=$(mktemp)
  git diff --binary "$(local_tree)" "$target" -- "${PS[@]}" >"$patch"
  if [[ -s $patch ]]; then
    if [[ -n $prefix ]]; then
      git apply --index --directory="$prefix" "$patch"
    else
      git apply --index "$patch"
    fi
  fi
  printf 'sca4dj-sync: 公共路径已对齐到 %s 并暂存。\n' "${target:0:9}"
  print_trailers "$target" "$target" "$target"
}

do_pick() {
  local commit=$1
  [[ -n $commit ]] || die '用法：pick <提交号>'
  ensure_clean
  ensure_source
  load_state_or_die
  commit=$(git rev-parse --verify "${commit}^{commit}")
  git merge-base --is-ancestor "$commit" "$source_ref" ||
    die "${commit:0:9} 不在 ${source_ref} 的历史中。"
  load_pathspec "$source_ref"
  patch=$(mktemp)
  git diff --binary "${commit}^1" "$commit" -- "${PS[@]}" >"$patch"
  [[ -s $patch ]] || die "${commit:0:9} 没有改动公共路径。"
  if ! apply_patch "$patch"; then
    warn "应用 ${commit:0:9} 时有冲突，冲突已留在工作树；解决后提交。"
  fi
  print_trailers "$BASE" "$SCANNED" "$commit" "$commit"
}

is_fix() {
  [[ $1 =~ ^fix(\([^\)]*\))?!?:\  ]]
}

do_sync() {
  local target expected drift commit subject
  local -a applied=() skipped=()
  [[ $track == frozen ]] && die 'track=frozen 不再跟随公共模块；需要某个修复时使用 pick <提交号>。'
  ensure_clean
  ensure_source
  load_state_or_die
  target=$(git rev-parse "$source_ref")
  load_pathspec "$source_ref"

  expected=$(expected_tree "$BASE")
  [[ -n $expected ]] || die '无法在基线上重建已应用的提交，不能同步；请先检查历史中的 trailer。'
  drift=$(drift_files "$expected")
  if [[ -n $drift ]]; then
    printf '%s\n' "$drift" >&2
    die '以上公共路径与基线不一致；请先把这些修改提取进公共模块，或在 .sca4dj-sync 的 pending 中登记。'
  fi

  patch=$(mktemp)

  if [[ $track == dev ]]; then
    if [[ $BASE == "$target" ]]; then
      printf 'sca4dj-sync: 已经是最新版本。\n'
      return 0
    fi
    git merge-base --is-ancestor "$BASE" "$target" || die '目标提交早于已记录的基线。'
    git diff --binary "$BASE" "$target" -- "${PS[@]}" >"$patch"
    if [[ -s $patch ]] && ! apply_patch "$patch"; then
      warn '补丁有冲突，冲突已留在工作树；解决后提交。'
    fi
    print_trailers "$target" "$target" "$target"
    report_keep "$BASE" "$target"
    return 0
  fi

  # track=fixes：只应用 fix 类型的提交，其余记录在案。
  if [[ $SCANNED == "$target" ]]; then
    printf 'sca4dj-sync: 已经检查到最新版本。\n'
    return 0
  fi
  git merge-base --is-ancestor "$SCANNED" "$target" || die '目标提交早于已检查的位置。'
  for commit in $(git rev-list --first-parent --reverse "${SCANNED}..${target}" -- "${PS[@]}"); do
    subject=$(git show -s --format=%s "$commit")
    if ! is_fix "$subject"; then
      skipped+=("${commit:0:9} ${subject}")
      continue
    fi
    git diff --binary "${commit}^1" "$commit" -- "${PS[@]}" >"$patch"
    [[ -s $patch ]] || continue
    applied+=("$commit")
    if ! apply_patch "$patch"; then
      warn "应用 ${commit:0:9} 时有冲突，冲突已留在工作树；解决后提交，下次同步从它之后继续。"
      print_trailers "$BASE" "$commit" "$commit" "${applied[@]}"
      return 1
    fi
  done
  printf '已应用 %d 个修复，跳过 %d 个非修复提交。\n' "${#applied[@]}" "${#skipped[@]}"
  if ((${#skipped[@]} > 0)); then
    printf '未应用的提交（需要时用 pick 单独应用）：\n'
    printf '  %s\n' "${skipped[@]}"
  fi
  print_trailers "$BASE" "$target" "$target" "${applied[@]}"
  report_keep "$SCANNED" "$target"
}

case ${1:-} in
  check) do_check "${2:-}" ;;
  sync) do_sync ;;
  pick) do_pick "${2:-}" ;;
  baseline) do_baseline "${2:-}" ;;
  export) do_export "${2:-}" ;;
  *)
    sed -n '2,12p' "$0" >&2
    exit 2
    ;;
esac
