# 简遇 1.2.2 离线交付与启动

以下镜像已从开发机的 Docker 镜像库导出，目标平台为 Linux amd64。使用项目前缀固定标签，避免导入时改写其他项目的通用标签。镜像归档不包含现有数据库的数据、密码或简历。

| 归档 | 导入后的镜像 | 用途 |
|---|---|---|
| [mysql-8.0.46-linux-amd64.tar](images/mysql-8.0.46-linux-amd64.tar) | `resumei/mysql:8.0.46` | Compose 的数据库服务 |
| [frontend-bases-linux-amd64.tar](images/frontend-bases-linux-amd64.tar) | `resumei/node:22.23.5-alpine`、`resumei/nginx:1.31.11-alpine` | 前端编译和静态文件服务的基础镜像 |
| [backend-bases-linux-amd64.tar](images/backend-bases-linux-amd64.tar) | 当前归档：`resumei/maven:3.9-jdk21`、`resumei/java:21-jre`；Java 25 目标：`resumei/maven:3.9-jdk25`、`resumei/java:25-jre` | 后端编译和运行的基础镜像 |
| [resumei-1.2.2.tar](images/resumei-1.2.2.tar) | `resumei/frontend:1.2.2`、`resumei/backend:1.2.2` | 前后端成品镜像 |

**部署成品**只需应用归档、MySQL 归档、`compose.yaml` 与安全生成的部署凭据。**离线编译**还需项目源码、两份基础镜像归档和 [Maven 与 npm 缓存](deps/build-cache-linux-amd64-1.1.0.tar)。所有 tar 文件均已排除在 Git 之外。目标机须预装 Docker Engine 和 Docker Compose，或开启 Linux 容器的 Docker Desktop。以下命令均从仓库根目录执行。

Java 25 离线编译需重新生成 `backend-bases-linux-amd64.tar`，使其包含表中的 Java 25 目标镜像标签；部署前也需从更新后的源码重建后端应用镜像。现有基础镜像归档和预构建应用镜像仍使用 Java 21。重新导出归档后，须同步更新 `images/SHA256SUMS`。

1.2.2 沿用 1.1.0 离线依赖缓存。升级沿用原有数据库卷、简历卷和密钥。从 1.2.0 或 1.2.1 升级无需新增表或迁移数据。旧报告继续可查，新版评分和企业简历评价使用 DeepSeek。更早版本升级时由 Flyway V2 新增核实记录表，原有投递无须重新提交。核实附件随数据库备份，旧版本镜像无法处理新核实记录。

## 1. 校验并导入

Linux 或 Git Bash 下执行以下命令。示例针对完整交付目录。若仅携带两份成品归档，需只核对对应的两条校验值并导入这两个镜像包。

```sh
(
  set -e
  cd offline/images
  sha256sum -c SHA256SUMS
  docker image load -i mysql-8.0.46-linux-amd64.tar
  docker image load -i frontend-bases-linux-amd64.tar
  docker image load -i backend-bases-linux-amd64.tar
  docker image load -i resumei-1.2.2.tar
)
```

PowerShell 下执行以下命令。

```powershell
foreach ($line in Get-Content offline/images/SHA256SUMS) {
    $hash, $name = $line -split '  ', 2
    $file = Join-Path 'offline/images' $name
    if ((Get-FileHash -LiteralPath $file -Algorithm SHA256 -ErrorAction Stop).Hash -ne $hash) { throw "Checksum mismatch $name" }
    docker image load -i $file
    if ($LASTEXITCODE -ne 0) { throw "Load failed $name" }
}
```

## 2. 准备首次启动的密码

只对新数据库生成一次。保存好四个文件，`admin_password` 仅用于首次初始化管理员，`data_key` 用于加密业务数据和 AI 密钥，重新部署时沿用原密码，已有数据卷的密码不会因为替换文件而自动变更。默认密码目录为 `offline/secrets/`，可通过 `RESUMEI_SECRETS_DIR` 指向仓库外的私有目录。

Linux 或 Git Bash 下可从系统随机源生成。

```sh
(
  set -eu
  umask 077
  dir=${RESUMEI_SECRETS_DIR:-offline/secrets}
  mkdir -p "$dir"
  set -C
  for name in mysql_root_password mysql_password admin_password data_key; do
    [ ! -e "$dir/$name" ] || continue
    od -An -N32 -tx1 /dev/urandom | tr -d ' \n' > "$dir/$name"
    [ "$(wc -c < "$dir/$name")" -eq 64 ]
  done
)
```

PowerShell 7.2 或以上版本下可使用系统随机数生成器。

```powershell
$dir = $env:RESUMEI_SECRETS_DIR ?? 'offline/secrets'
New-Item -ItemType Directory -Force -Path $dir | Out-Null
foreach ($name in 'mysql_root_password','mysql_password','admin_password','data_key') {
    $path = Join-Path $dir $name
    if (Test-Path -LiteralPath $path) { continue }
    $value = [Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(32))
    Set-Content -LiteralPath $path -Value $value -Encoding ascii -NoNewline
}
```

## 3. 禁止拉取镜像并启动

```sh
docker compose config --quiet
docker compose up -d --no-build --pull never --wait
docker compose ps
```

服务通过实际 SQL 查询检查健康状态。数据库仅加入内部网络 `database`，不向宿主机发布端口。后端接入该网络后连接 `db:3306/resumei`，使用账号 `resumei` 和 `mysql_password`。日常停止可用 `docker compose down`，保留数据卷和密码文件。数据库的备份与恢复需另外安排。

打开 [简遇](http://127.0.0.1:18080/)。主站不预置招聘数据。管理员在首次登录改密后进入「模型配置」。不填密钥仍可使用人工流程。停止服务请保留命名卷，切勿在升级时重新生成 `data_key`。

## 4. 使用随附的缓存离线构建

构建目标为 Linux amd64。先载入两个基础镜像包。新机器将 `offline/deps/build-cache-linux-amd64-1.1.0.tar` 从仓库根目录解包，产生 `backend/.m2` 和 `frontend/.npm/_cacache`。本机已准备好这两个目录，可直接执行打包脚本。缓存与本版 pom 和 npm 锁文件配套，更改依赖后应重新准备。

```sh
(cd offline/deps && sha256sum -c SHA256SUMS)
tar -xf offline/deps/build-cache-linux-amd64-1.1.0.tar
sh script/build-images.sh --tag 1.2.2
```

```powershell
$expected = (Get-Content offline/deps/SHA256SUMS) -split '  '
if ((Get-FileHash offline/deps/build-cache-linux-amd64-1.1.0.tar).Hash -ne $expected[0]) { throw 'Checksum mismatch' }
tar.exe -xf offline/deps/build-cache-linux-amd64-1.1.0.tar
./script/build-images.ps1 -Tag 1.2.2
```

构建脚本传入 `--network=none --pull=false`，Dockerfile 分别运行 `npm ci --offline` 和 `mvn -o`，构建容器无需联网。要求 Docker 的本地构建器可见所有基础镜像，文件缺失时先恢复归档。新环境中 Docker Engine、Compose、构建器本身应已装好。两套脚本均可另加归档参数，详见技术文档第 11 节。

## 5. 联网范围与备份

云端文本生成和向量服务需要外网。离线时可维护简历、岗位、投递和流程，查看已有材料。DeepSeek 不可用时暂停发布新分数。百炼单独不可用时，DeepSeek 仍可读取脱敏字段进行评分。迁移已有系统时，除镜像外还要备份并恢复 MySQL 数据、简历文件卷和原有加密密钥。不要把密码或密钥放进公开归档。
