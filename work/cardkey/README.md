# 卡密校验服务（rea-cardkey）

给 rea羽毛球 App 用的卡密校验服务：服务器在阿里云 ECS 上用 Python 3 标准库跑 HTTPS，
管理命令在服务器本机执行，本机通过 `workbench exec` 调用。

- 服务器：`47.108.21.100:8443`（ECS `i-2vc290uhfsdotryikg4m`，区域 `cn-chengdu`）
- 部署目录：`/opt/rea-cardkey/`（`server.py`、`store.py`、`admin.py`、`cardkeys.db`、`tls/`）
- systemd 服务：`rea-cardkey.service`

> 测试专用卡密由测试版 App 本地识别，服务端不需要认识它，也不在这里处理。
>
> App 端首次激活说明见 `work/app/android/README.md`「首次打开：卡密激活」：
> `trial` 测试版本地接受 `REA-TEST-0000-0001`（无需联网），`prod` 正式版只走这里校验；
> App 固定信任 `server-cert.pem`（放在 `app/src/main/res/raw/cardkey_cert.pem`），
> 更新证书时要同步替换 App 里的那份。

## 目录

| 文件 | 说明 |
|---|---|
| `server.py` | HTTPS 服务，只暴露 `/healthz` 和 `/api/v1/activate` |
| `store.py` | 卡密生成、规范化、哈希、激活记录（SQLite） |
| `admin.py` | 服务器端管理命令（只在本机/workbench 用，不暴露公网） |
| `rea-cardkey` | 本机管理脚本，通过 `workbench exec` 调用服务器 `admin.py` |
| `deploy/rea-cardkey.service` | systemd 单元文件示例 |
| `server-cert.pem` | 自签公开证书（只含公钥，可进仓库）；私钥只在服务器 `tls/server.key` |
| `test_store.py` | 存储逻辑单测 |

## API 契约

Base：`https://47.108.21.100:8443`（自签证书，客户端需信任 `server-cert.pem` 或做证书固定）。

### `GET /healthz`

```json
{"ok":true}
```

### `POST /api/v1/activate`

请求头 `Content-Type: application/json`，请求体不超过 4KB：

```json
{"card_key":"REA-0022-ABCD-EFGH","install_id":"11111111-1111-1111-1111-111111111111"}
```

- `card_key`：非空字符串；校验时去掉所有空白和连字符、忽略大小写，带不带连字符都识别。
- `install_id`：非空字符串，不超过 100 字符，建议用 App 安装 UUID。

响应均为 HTTP 200 JSON：

| 情况 | 响应 |
|---|---|
| 有效且启用 | `{"valid":true,"serial":"0022"}` |
| 不存在/格式不对 | `{"valid":false,"reason":"invalid"}` |
| 已停用 | `{"valid":false,"reason":"disabled"}` |

- 同一 `install_id` 重复校验只更新「最后验证时间」，不重复计数；换一个 `install_id` 激活计数 +1。
- 卡密永久有效，不限制激活手机台数；可手动停用/启用。
- 请求体过大、JSON 不合法、字段缺失/类型不对 → HTTP 400 `{"valid":false,"error":"..."}`；
  服务内部异常 → HTTP 500 `{"valid":false,"error":"internal_error"}`，不返回堆栈。
- 数据库只保存卡密 SHA-256 哈希和序号，不保存明文；日志不写完整卡密。

示例：

```bash
curl --cacert work/cardkey/server-cert.pem \
  -X POST https://47.108.21.100:8443/api/v1/activate \
  -H 'Content-Type: application/json' \
  -d '{"card_key":"REA-0022-XXXX-XXXX","install_id":"11111111-1111-1111-1111-111111111111"}'
```

## 本机管理命令

在仓库根目录运行，脚本会调用 `workbench exec` 在服务器上执行 `admin.py`：

```bash
work/cardkey/rea-cardkey health                           # 用仓库证书校验服务器，输出 {"ok":true}
work/cardkey/rea-cardkey create --count 20 --label 首批   # 生成 20 张，明文只显示这一次
work/cardkey/rea-cardkey create --count 20 --label 首批 --out /仓库外/路径/卡密.txt
work/cardkey/rea-cardkey list                            # 序号、标签、状态、激活次数
work/cardkey/rea-cardkey disable --serial 0022
work/cardkey/rea-cardkey enable --serial 0022
work/cardkey/rea-cardkey activations --serial 0022       # 安装编号和激活/验证时间
```

`create --out <路径>` 先预检目标可写、再调用远端生成，成功后把完整明文原子保存为 0600 文件，
避免明文生成后丢失而作废；终端只打印保存路径和汇总。

注意：`create` 输出的明文卡密**只在创建时显示一次**，数据库只存哈希，之后查不回来，
请立即保存到仓库外的安全文件（例如 `<仓库外路径>/rea-cardkey-batch.txt`）。

脚本只包含实例 ID、区域等公开信息，不含任何密码、私钥或 token；参数经过校验和
`shlex.quote` 转义，不会把用户输入原样拼进远端 shell。

## 部署 / 更新

1. 上传文件到服务器（示例）：

   ```bash
   for f in server.py store.py admin.py; do
     workbench upload -i i-2vc290uhfsdotryikg4m -r cn-chengdu -f work/cardkey/$f /opt/rea-cardkey/
   done
   workbench upload -i i-2vc290uhfsdotryikg4m -r cn-chengdu -f work/cardkey/deploy/rea-cardkey.service /etc/systemd/system/
   ```

2. 首次部署时创建目录并设权限：

   ```bash
   workbench exec -i i-2vc290uhfsdotryikg4m -r cn-chengdu --command '
     mkdir -p /opt/rea-cardkey/tls && chmod 700 /opt/rea-cardkey &&
     chmod 700 /opt/rea-cardkey/*.py && chown -R root:root /opt/rea-cardkey'
   ```

3. 启用并重启服务：

   ```bash
   workbench exec -i i-2vc290uhfsdotryikg4m -r cn-chengdu --command '
     systemctl daemon-reload && systemctl enable rea-cardkey &&
     systemctl restart rea-cardkey && systemctl status rea-cardkey --no-pager'
   ```

4. 本机验证：

   ```bash
   curl --cacert work/cardkey/server-cert.pem https://47.108.21.100:8443/healthz
   # {"ok":true}
   ```

服务监听 `0.0.0.0:8443`，systemd 配置了开机自启和异常自动重启（`Restart=always`）。

## 证书

- 自签证书：CN/SAN 为 IP `47.108.21.100`，有效期 3650 天。
- 私钥 `/opt/rea-cardkey/tls/server.key` 只在服务器上（权限 600），不进仓库。
- 当前公开证书 SHA-256 指纹：`75:29:18:58:E2:71:8F:6A:CE:84:C1:9C:AB:A8:49:D9:4D:7B:55:E3:FD:1B:45:F8:4E:56:3A:C0:71:7F:DB:2A`。
- 更新证书：在服务器重新生成 `tls/server.crt` 和 `tls/server.key`（命令见下），把新 `server.crt`
  下载覆盖仓库的 `work/cardkey/server-cert.pem`，再 `systemctl restart rea-cardkey`；
  App 侧如果固定了证书需要同步更新。

```bash
cd /opt/rea-cardkey/tls
openssl req -x509 -newkey rsa:2048 -nodes -sha256 -days 3650 \
  -keyout server.key -out server.crt \
  -subj "/CN=47.108.21.100/O=rea-badminton" \
  -addext "subjectAltName=IP:47.108.21.100" \
  -addext "basicConstraints=critical,CA:FALSE" \
  -addext "keyUsage=critical,digitalSignature,keyEncipherment" \
  -addext "extendedKeyUsage=serverAuth"
chmod 600 server.key && chmod 644 server.crt
systemctl restart rea-cardkey
```

## 本地开发与测试

```bash
cd work/cardkey && python3 -m unittest -v
```

CI（`.github/workflows/test.yml`）目前只跑 `work/booking` 的单测，本目录单测可手动运行。
