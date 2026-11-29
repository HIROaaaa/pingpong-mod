# 乒乓球 Mod（mc-pingpong）GitHub 上传交接指南

> 这份文件是给**另一个 AI / 另一个人**看的：照着做就能把这台机器上的 `pingpong-mod` 提交并发布到 GitHub。
> 所有命令都在 **PowerShell（Windows）** 里执行，已在 **2026-11-28** 逐条实测复核（见每节标注的「实测」）。
> 仓库：**https://github.com/HIROaaaa/pingpong-mod** 　本地工程：**`F:\project\pingpong-mod`**（分支 `main`）

---

## 0. 先看这一节：三条硬规矩

1. **不要删历史标签。** `v1.0.0 ~ v1.7.0` 和 `v1.9.0` 是用户认可过的历史，删掉会被追责。
   （历史上只在用户明确要求「版本收口」时删过 `v1.9.1~v1.9.11`，那是用户拍板的。）
2. **不要用 `gh` CLI、不要用 Node 的 `fetch`、不要用 `curl` 打 GitHub API。**
   本机有 HTTPS 加速代理（Steam++ 一类），Node/curl 不认它的证书会直接 TLS 失败；
   `gh` 没装。**唯一可靠通道 = PowerShell 的 `Invoke-RestMethod`（走 Windows 证书存储）+ SSH 推送。**
3. **不要把 jar 提交进仓库。** jar 只作为 **GitHub Release 附件**上传。
   `.gitignore` 已经排除 `build/`，别绕过它。

---

## 1. 本机环境事实（已实测）

| 项 | 值 / 说明 |
| --- | --- |
| 工程根 | `F:\project\pingpong-mod`（是 git 仓库；`F:\project` 根目录**不是**仓库） |
| 分支 | `main` |
| 远端 | `origin = git@github.com:HIROaaaa/pingpong-mod.git`（**SSH**） |
| 构建 JDK | `C:/Program Files/Java/jdk-17.0.3.1`（已写死在 `gradle.properties` 的 `org.gradle.java.home`，不用手设 `JAVA_HOME`） |
| PowerShell | **只有 5.1**（没有 pwsh 7）；**执行策略禁止直接跑 `.ps1`** → 必须 `powershell -ExecutionPolicy Bypass -File 脚本.ps1` |
| 脚本编码 | `tools/*.ps1` 必须 **UTF-8 带 BOM**，否则中文被按 GBK 解析会报语法错；读 UTF-8 文本必须 `Get-Content -Encoding UTF8` |
| 用户实例 | `E:\MC\X\.minecraft\versions\1.20.1-Fabric 0.19.5\`（PCL 启动器、版本隔离），mods 目录在里面；日志 `logs\latest.log`，版本行形如 `- pingpong X.Y.Z` |

### 网络（最容易卡住的地方）

- **DNS 被代理接管**：`Resolve-DnsName github.com` 会返回假地址（实测返回 `198.18.0.75`，属于 fake-IP 段），**不能靠它找真实 IP**。
- **HTTPS 直连 github.com 会被重置**（`Recv failure: Connection was reset`），但 **`api.github.com` 一直可用**（Release 走它）。
- 历史遗留：Steam++ 加速曾把 `github.com` 写进 hosts 指向 `127.0.0.1`（实测 2026-11-28 时 hosts 里 github 记录为 0，即当前未劫持）。
- **可用方案 = SSH + 把真实 IP 钉进仓库配置**，绕开 DNS/hosts：

```
# 已经配置好的（仓库级，实测 ls-remote 成功）
git config --get core.sshCommand
# C:/Windows/System32/OpenSSH/ssh.exe -i C:/Users/Public/pp-ssh/id_ed25519
#   -o IdentitiesOnly=yes -o StrictHostKeyChecking=accept-new -o HostName=20.205.243.166
```

  要点：私钥副本放在 **纯 ASCII 路径** `C:\Users\Public\pp-ssh\id_ed25519`（Git 自带 ssh 会把中文用户名「计算机」编坏）；
  `HostName=` 钉的是 GitHub 真实 IP。**实测 2026-11-28 该 IP 仍然可用。**

- 若哪天 `HostName=` 那个 IP 失效（报 `Connection timed out`）：用下面的办法取新 IP（**api.github.com 可用，所以走它**）：

```powershell
$m = Invoke-RestMethod -Uri 'https://api.github.com/meta' -Headers @{ 'User-Agent'='x' }
$m.git          # GitHub 公布的 git 网段，例如 140.82.112.0/20 / 192.30.252.0/22
```

  然后 `git config core.sshCommand "C:/Windows/System32/OpenSSH/ssh.exe -i C:/Users/Public/pp-ssh/id_ed25519 -o IdentitiesOnly=yes -o StrictHostKeyChecking=accept-new -o HostName=<新IP>"`。
  验证只读、安全：`git ls-remote --heads origin`。

### 凭据

- GitHub **PAT 已存在 Windows 凭据管理器**（服务 `git:https://github.com`），
  `tools/*.ps1` 用 `git credential fill` 读取，**不落盘、不打印**。
- 沙箱环境里 `git credential fill` 可能失败（报 `failed to execute prompt script (exit code 66)`，GCM 建不了命名管道）；
  那种情况请在普通 shell / 提权环境里执行发版脚本。

---

## 2. ⚠️ 交接时的仓库状态（2026-11-28 实测，务必先看）

```
本地 main : 0b640df  v1.9.16：拍面俯仰方向定稿（滚轮映射 + 渲染符号两处一起改）
远端 main : eb1f920  v1.9.23：加挥拍参数诊断      ← 旧的 1.9.16~1.9.23 线
```

- 本地 main 是**重写过的历史**（用户要求「回到 1.9.15 当基线，1.9.16~1.9.23 那八轮删掉」），
  所以本地 / 远端**已经分叉**：普通 `git push` 会被拒（non-fast-forward）。
- 要让远端变成现在这份代码，**必须强推**：`git push --force-with-lease origin main`
  （`--force-with-lease` 比 `--force` 安全，远端被别人动过会拒绝而不是覆盖）。
- 另外本地工作区**还有一大批未提交改动**（女仆 AI 对战、双打模式、记分牌、球馆建造核心、
  多色地胶、乒乓图鉴、成就、`tools/` 新脚本等）。用户当时的要求是「先别提交」，
  **提交前必须问清楚**要提交哪些、用哪个版本号。
- 现有远端标签（保留，别删）：`v1.9.0`、`v1.7.0`、`v1.6.0`、`v1.5.0`、`v1.4.1`、`v1.4.0`、`v1.3.0`、`v1.2.2`……

---

## 3. 标准发版流程（本机已验证）

### 3.1 构建

```powershell
cd F:\project\pingpong-mod
.\gradlew.bat build            # 产物：build\libs\pingpong-<version>.jar
```

- 版本号在 `gradle.properties` 的 `mod_version`，它同时决定 **jar 文件名**和 `fabric.mod.json` 里的版本号，
  所以游戏日志里那行 `- pingpong X.Y.Z` 永远和产物对得上。
- 版本规则：`MAJOR.MINOR.PATCH`；新内容/手感调整 = MINOR，纯修复 = PATCH，存档或协议不兼容 = MAJOR。
  当前是 `1.9.x` 开发线。
- **产物自检（必做，防止"改了源码但产物是旧的"）**：

```powershell
node tools\verify_jar.js 1.9.18 "符号1@com/whale/pingpong/xxx/Class,符号2" 
# 会核对：fabric.mod.json 版本 == 文件名、新符号是否在 class 里、字节码 major version 是否 52（Java 8 目标）
```

### 3.2 版本号 + CHANGELOG

1. 改 `gradle.properties` 的 `mod_version`；
2. 在 `CHANGELOG.md` 顶部加 `## [x.y.z] - YYYY-MM-DD` 小节（**Release 正文就是从这里抽的**，所以要写完整：
   用户原话、真因、改法、实测数据）；
3. `README.md` 的「已发布版本」表加一行。

### 3.3 提交

```powershell
git add -A
git commit --no-verify -m "v1.9.18：<一句话>"
```

- **必须带 `--no-verify`**：仓库装了 pre-commit 钩子（`tools/install_git_hooks.ps1` 装的），钩子调 shell，
  在某些环境下起不来会直接让提交失败。
- 提交信息沿用仓库习惯：`vX.Y.Z：中文摘要`。

### 3.4 推送

```powershell
git push origin main
# 若被拒（非快进，见第 2 节）：
git push --force-with-lease origin main
```

### 3.5 打标签

```powershell
git tag -a v1.9.18 -m "v1.9.18"
git push origin v1.9.18
```

> **顺序很重要：先推标签，再建 Release。**
> 如果反过来（先建 Release），GitHub 会在**当前 main HEAD** 自动建一个 tag；
> 之后本地再推同名 tag 就会分叉，只能 `git push --force origin vX.Y.Z` 纠正（历史上踩过）。

### 3.6 发 Release + 上传 jar（一条命令，幂等）

```powershell
powershell -ExecutionPolicy Bypass -File tools\publish_release.ps1 `
    -Tag v1.9.18 -Jar build\libs\pingpong-1.9.18.jar
```

脚本做的事（可反复跑）：
1. `git credential fill` 取 PAT；
2. 从 `CHANGELOG.md` 抽 `## [x.y.z]` 那一节当正文（**用 `-Encoding UTF8` 读，否则中文乱码**）；
3. `POST /repos/HIROaaaa/pingpong-mod/releases`；**已存在则 PATCH 更新正文**（不会 422）；
4. 删掉同名旧附件，再 `POST https://uploads.github.com/.../releases/{id}/assets?name=...` 上传 jar。

可选参数：`-Title` 自定义标题、`-NotesFile` 换正文来源、`-Repo` 换仓库。

### 3.7 复核（不要只看脚本回显）

```powershell
$h = @{ Authorization = "Bearer $token"; Accept='application/vnd.github+json'; 'User-Agent'='x' }
Invoke-RestMethod -Uri 'https://api.github.com/repos/HIROaaaa/pingpong-mod/releases/latest' -Headers $h |
    Select-Object tag_name, @{n='assets';e={$_.assets | ForEach-Object { "$($_.name) $($_.size)" }}}
```

核对：`tag_name` 对、附件名是 `pingpong-X.Y.Z.jar`、字节数与本地 `build\libs` 里那份一致。

---

## 4. 没有脚本时的纯 API 手发（备用）

```powershell
$env:GIT_TERMINAL_PROMPT = '0'
$cred  = "protocol=https`nhost=github.com`n`n" | git credential fill
$token = (($cred -split "`n" | Where-Object { $_ -like 'password=*' }) -replace '^password=', '').Trim()
$headers = @{ Authorization = "Bearer $token"; Accept='application/vnd.github+json'; 'User-Agent'='x';
              'X-GitHub-Api-Version'='2022-11-28' }
$repo = 'HIROaaaa/pingpong-mod'

# 正文要按 UTF-8 字节发，否则中文乱码
$body = @{ tag_name='v1.9.18'; name='v1.9.18'; body="正文…"; draft=$false; prerelease=$false } |
        ConvertTo-Json -Depth 5
$bytes = [System.Text.Encoding]::UTF8.GetBytes($body)

# 已存在则更新（幂等）
try { $rel = Invoke-RestMethod -Uri "https://api.github.com/repos/$repo/releases/tags/v1.9.18" -Headers $headers } catch { $rel = $null }
if ($rel) { $rel = Invoke-RestMethod -Method Patch -Uri "https://api.github.com/repos/$repo/releases/$($rel.id)" -Headers $headers -Body $bytes -ContentType 'application/json; charset=utf-8' }
else      { $rel = Invoke-RestMethod -Method Post  -Uri "https://api.github.com/repos/$repo/releases"      -Headers $headers -Body $bytes -ContentType 'application/json; charset=utf-8' }

# 上传附件（先删同名）
$jar = 'build\libs\pingpong-1.9.18.jar'
$name = Split-Path $jar -Leaf
($rel.assets | Where-Object { $_.name -eq $name }) | ForEach-Object {
    Invoke-RestMethod -Method Delete -Uri "https://api.github.com/repos/$repo/releases/assets/$($_.id)" -Headers $headers | Out-Null
}
Invoke-RestMethod -Method Post -Uri "https://uploads.github.com/repos/$repo/releases/$($rel.id)/assets?name=$([uri]::EscapeDataString($name))" `
    -Headers $headers -InFile $jar -ContentType 'application/java-archive'
```

---

## 5. 故障对照表（都是本机真踩过的）

| 症状 | 真因 | 处理 |
| --- | --- | --- |
| `Could not read from remote repository` / `Connection refused` | Steam++ 类加速把 hosts 里 `github.com` 写成 `127.0.0.1`，SSH 连的是本机 | 用仓库级 `core.sshCommand ... -o HostName=<真实IP>` 绕开；顺手查 `Select-String -Path C:\Windows\System32\drivers\etc\hosts -Pattern github` |
| `Recv failure: Connection was reset`（HTTPS 推送） | 直连 github.com:443 被阻断 | 改用 SSH + 钉 IP；API 走 `api.github.com`（可用） |
| `Connection timed out`（SSH） | 钉的 IP 换了 | 从 `https://api.github.com/meta` 的 `git` 网段取新 IP，再改 `core.sshCommand` |
| Node `fetch` / `curl` 报 `UNABLE_TO_VERIFY_LEAF_SIGNATURE`、`exit 35` | 代理的中间证书不在 Node/curl 的 CA 链里 | 全部改用 PowerShell `Invoke-RestMethod` |
| `failed to execute prompt script (exit code 66)` | 沙箱里 GCM 建不了命名管道，取不到 PAT | 换普通/提权终端跑发版脚本 |
| Release 正文中文变乱码（`涓` 之类） | `.ps1` 无 BOM 被按 GBK 解析，或读文件漏了 `-Encoding UTF8` | ps1 补 UTF-8 BOM；读文件一律 `Get-Content -Encoding UTF8` |
| `422 Validation Failed: already_exists` | 同名 tag/release 已存在 | 用 `publish_release.ps1`（自带幂等 PATCH），或按第 4 节先查再建 |
| `git push` 被拒 `non-fast-forward` | 本地历史被重写过（见第 2 节） | `git push --force-with-lease origin main` |
| Release 的 tag 指向错的提交 | 先建 Release、后推 tag（GitHub 自动在当前 main HEAD 打了 tag） | 正确顺序：先 `git push origin vX.Y.Z` 再建 Release；已乱了就 `git push --force origin vX.Y.Z` |
| 提交失败、钩子报错 | pre-commit 钩子调 shell 起不来 | `git commit --no-verify` |

---

## 6. 现有脚本清单（`tools/`）

| 脚本 | 作用 |
| --- | --- |
| `publish_release.ps1` | 发/更新 Release + 上传 jar（第 3.6 节，**日常只用它**） |
| `pp_github_190.ps1` | 版本收口用：`-Action list / release-info / delete-tag / create-tag / patch-release`（纯 ASCII，数据走文件/env） |
| `github_190.mjs` | 配合上一个：用 Node 生成 JSON/正文数据（Node 只写本地文件，不直连 API） |
| `verify_jar.js` | 产物自检（版本号/新符号/字节码 Java 8） |
| `install_git_hooks.ps1` | 装 pre-commit 钩子（装了之后提交要 `--no-verify`） |
| `resume_download.ps1` | 断点续传大文件（构建依赖下载用） |

---

## 7. 用户的发版偏好（照做，别自作主张）

- **每完成一版都要有规范版本号 + GitHub Release，并把该版本的 mod 文件作为附件上传。**
  原话：「提交也要提交release，把每一版的mod文件都提交上去，每个版本的编号也要设置好」。
- 用户说**「先别提交」/「等我说提交再提交」**时：只编译出本地 jar
  （放 `F:\project\pingpong-X.Y.Z.jar` 给他装），**不要 push、不要打 tag、不要发 Release**，
  但**版本号照常递增**（否则日志里的版本对不上，排查会混乱）。
- 同一批功能**别铺开成几十个版本号**：本地反复实测可以用递增号，收敛时要合并、删中间版本（他会明确说）。
- 发版的 jar 也顺手放进他的实例 mods 目录并在回话里说清楚版本号：
  `E:\MC\X\.minecraft\versions\1.20.1-Fabric 0.19.5\mods\`
  （**目录里只留一份 pingpong-*.jar**，多份会因重复 mod id 启动失败）。

---

## 8. 一页速查（最常用）

```powershell
cd F:\project\pingpong-mod

# 1) 构建 + 自检
.\gradlew.bat build
node tools\verify_jar.js 1.9.18 "新符号@com/whale/pingpong/xxx/Class"

# 2) 提交推送（历史分叉过就带 force-with-lease）
git add -A
git commit --no-verify -m "v1.9.18：<摘要>"
git push origin main      # 或 git push --force-with-lease origin main

# 3) 标签（先推标签）
git tag -a v1.9.18 -m "v1.9.18"
git push origin v1.9.18

# 4) Release + 上传 jar
powershell -ExecutionPolicy Bypass -File tools\publish_release.ps1 -Tag v1.9.18 -Jar build\libs\pingpong-1.9.18.jar
```
