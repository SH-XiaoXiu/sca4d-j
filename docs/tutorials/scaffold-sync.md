# 同步公共模块

场景：具体应用仓库把 `core/`、`modules/`、`gateway/` 和 `tools/` 等公共路径与 Sca4d-J 保持一致，按项目所处阶段决定接收哪些新提交，并把应用中沉淀的通用实现提取进 Sca4d-J。

具体应用仓库和 Sca4d-J 是两个独立的 Git 仓库。公共路径的内容来自 Sca4d-J 的某个提交，称为基线；具体应用只通过 `tools/sca4dj-sync/sca4dj-sync.sh` 更新它们，脚本只暂存变更，由开发者自己提交，签名确认照常进行。

## 实现步骤

### 1. 获取 Sca4d-J

在具体应用仓库添加只读远端：

```bash
git remote add sca4dj <Sca4d-J 仓库地址>
git remote set-url --push sca4dj DISABLED
git fetch sca4dj dev
```

推送地址设为 `DISABLED`，防止把具体应用的提交误推到 Sca4d-J。远端配置保存在本地 `.git/config`，新克隆的仓库需要重新添加。

### 2. 声明同步范围

Sca4d-J 根目录的 `sca4dj-sync.paths` 列出分发给具体应用的公共路径，不含示例应用、示例管理端和各类组合文件。具体应用在仓库根目录创建 `.sca4dj-sync`，只声明与默认不同的部分：

```bash
# scaffold 在仓库中的子目录，位于仓库根目录时留空
prefix=server
# 远端和分支，默认 sca4dj 和 dev
remote=sca4dj
branch=dev
# 本项目不同步的公共路径，空格分隔
exclude="docs/home docs/requirements"
# 公共路径内长期保留本项目差异的文件。同步不修改它们，只列出公共模块在这些路径上的变化
keep=""
# 已经发现、尚未提取进 Sca4d-J 的公共路径修改。check 和 sync 不因它们报错
pending=""
# 跟随方式：dev、fixes 或 frozen
track=dev
```

`track` 决定 `sync` 接收哪些提交：

| 取值 | 行为 | 适用阶段 |
|---|---|---|
| `dev` | 应用 Sca4d-J 的全部新提交 | 开发期，需要新功能 |
| `fixes` | 只应用 `fix` 类型的提交，其他提交列出并跳过 | 验收期，只接收缺陷修复 |
| `frozen` | `sync` 不再工作，只能用 `pick` 指定某一个提交 | 定版后 |

阶段变化时只修改 `track`，不需要改动历史。`fixes` 下某个修复依赖尚未应用的功能提交而产生冲突时，脚本停在该提交并留下冲突，开发者决定是否先用 `pick` 应用那个功能提交。

### 3. 建立或重建基线

首次使用，或应用中的公共路径已经偏离 Sca4d-J 很远时，一次性对齐到指定提交：

```bash
git fetch sca4dj dev
tools/sca4dj-sync/sca4dj-sync.sh baseline
```

脚本把 `exclude` 和 `keep` 之外的公共路径改成与目标提交一致并暂存。提交时附带脚本打印的 trailer：

```text
Sca4d-J-Base: <Sca4d-J 提交号>
Sca4d-J-Source: <该提交的标题>
```

之后脚本沿提交历史的第一父链查找最近的 `Sca4d-J-Base`，作为当前基线。基线提交号只记录在具体应用仓库。

### 4. 同步新提交

```bash
git fetch sca4dj dev
tools/sca4dj-sync/sca4dj-sync.sh sync
```

脚本要求工作树干净，并先检查公共路径是否与基线一致；存在 `pending` 之外的偏差时拒绝执行，应先把那些修改提取进 Sca4d-J。检查通过后，把基线到目标提交之间公共路径的差异作为补丁应用到应用仓库，已经修改过的文件按三方合并处理。冲突留在工作树，由开发者解决。

`fixes` 模式逐个应用 `fix` 提交，并打印被跳过的提交。脚本在 trailer 中额外记录：

```text
Sca4d-J-Scanned: <已检查到的 Sca4d-J 提交号>
Sca4d-J-Apply: <已应用的提交号>
```

`Sca4d-J-Base` 保持不变，`Sca4d-J-Scanned` 前进，下一次同步从它之后继续。

需要单独接收某个提交时：

```bash
tools/sca4dj-sync/sca4dj-sync.sh pick <提交号>
```

### 5. 检查一致性

```bash
tools/sca4dj-sync/sca4dj-sync.sh check
```

只读。以基线加上已经应用的 `Sca4d-J-Apply` 提交为期望状态，比较公共路径，并检查工作树是否有未提交的修改。可以放进持续集成和提交前检查。

### 6. 提取应用中的通用实现

适合不同具体应用共用的修改，在 Sca4d-J 自己的 worktree 中重新实现并提交，不把具体应用的提交、分支或补丁推送到 Sca4d-J。具体应用在公共路径中先改好并验证后，可以导出差异作为起点：

```bash
tools/sca4dj-sync/sca4dj-sync.sh export /tmp/public.patch
```

导出的补丁以 Sca4d-J 的目录结构为准，可以直接在 Sca4d-J worktree 中用 `git apply --3way` 应用。补丁仍然带有应用的包名、业务词和测试数据，必须在 Sca4d-J 中改写后再提交。Sca4d-J 的提交不得包含具体应用的包名、业务表、业务页面、业务 Topic 和环境地址。

提取完成前，应用中的公共路径修改在 `pending` 登记。合并进 Sca4d-J 后，在应用中执行 `sync` 或 `baseline` 取回，并删除 `pending` 中对应的条目。

## 公共模块提取候选

应用中暂时没有进入 Sca4d-J、但可能被其他应用复用的通用实现，登记在应用自己的工程文档中，使用下表格式：

| 候选 | 现状 | 说明 |
|---|---|---|
| 名称 | 当前所在位置 | 为什么通用、缺少什么才能提取 |

只有一个应用需要的新抽象、配置或依赖保留在应用中；第二个应用提出同样的需求，或它是 Sca4d-J 已有模块的缺陷时，再提取。提取完成后从表中删除。

## 失败结果与限制

- 同步失败时保留原基线。脚本不创建提交，冲突解决前不要提交 trailer。
- `check` 在 `fixes` 或 `frozen` 模式下需要在基线上重建已应用的提交；重建冲突时只检查工作树是否有未提交的修改，并给出提示。
- 公共模块的数据库结构变化时，应用已经发布的 Flyway 文件不得改写。首次部署前可以重新生成基线迁移；首次部署后必须增加向前迁移。
- 同步提交通过公共模块测试、应用编译、Spring 装配检查和新库迁移检查后，才继续开发。
- 具体应用的生产构建不依赖本地 Sca4d-J 目录、Sca4d-J 远端或 Git Submodule。交付前从全新克隆的仓库构建。

## 相关页面

- [构建、部署与排障](/tutorials/build-deploy-troubleshoot)
- [组装应用](/tutorials/assemble-application)
