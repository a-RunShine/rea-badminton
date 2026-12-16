# rea羽毛球 · 西南民大场馆预约

每天 18:00 学校放第二天的场地，用五个账号轮换查场、并行下单，把 18:00–22:00 还能约的 1~6 号室内羽毛球场次订完。

## 每天怎么跑

1. **17:30 前**启动，脚本会自己等到放场：

   ```bash
   cd <仓库根目录>
   nohup python3 -I work/booking/grab.py --live >> work/booking/data/stdout.log 2>&1 &
   ```

   在 Orca 工作树（worktree）里跑时，凭证和运行数据不在这个目录，先把主仓库里的凭证和数据接过来：

   ```bash
   ln -s <主仓库>/work/booking/{secrets,data} work/booking/
   ```

2. **17:30 / 17:58** 各查一次五个账号的登录，失效的弹通知并剔除。
3. **17:59:50** 开始查场：五个账号错开，约 1.1 秒一拍，只查 1~6 号片区。
4. **18:00** 放场后，最多五个账号同时各下一单；每个账号自己仍隔 5.6 秒。
5. **18:10** 停止开新单，已经发出去的等它返回。

不想等到晚上，可以先单独确认：

```bash
python3 -I work/booking/grab.py --check   # 只查登录
python3 -I work/booking/grab.py --query   # 只查场，不下单
```

## 账号怎么维护

- 五个人的登录凭证放在 `work/booking/secrets/`：`token.txt` 是你，`token-2.txt` 到 `token-5.txt` 是另外四个人。
- 只放能到场、能核销自己名下订单的人；凭证只在本机，不进仓库。
- 谁失效了会弹通知；重新登录后，把新凭证覆盖对应的 `token.txt` 文件，17:58 前覆盖都会生效。
- 同一时间只允许一个抢场进程；第二个会自己退出，日志里写「已有抢场进程在运行」。

## 结果怎么看

- **通知**：每成功一单弹一条，写清下单账号、时间、场地、订单号。
- **`work/booking/data/result.json`**：当晚所有订单；`orders` 里每单有订单号、场次、分区、下单账号。
- **`work/booking/data/run.log`**：每一拍查场、每次下单的原始记录；没抢到时看最后 30 行。
- 订单在哪个账号名下，就由那个人到场核销。

## 订单详情和截图

抢完之后要核对或转发每一单，用这两个只读工具：

```bash
python3 -I work/booking/tools/orders.py   # 终端表格：订单编号、核销人、状态、支付时间
python3 -I work/booking/tools/shots.py    # 每单一张详情页截图
```

也可以让抢场脚本收工后自己出图，加 `--shots`：

```bash
python3 -I work/booking/grab.py --live --shots
```

- 截图默认把「姓名」打码；文件名只用账号编号、日期、时段、场地，例如 `账号2-1209-1800-02号场.png`，不放姓名或学号。
- 截图存到 `work/booking/data/screenshots/<日期>/`，用系统 Chrome 按手机尺寸截。
- 想保留姓名原样加 `--no-blur`；截图依赖 playwright 和系统 Chrome，新机器先 `pip install playwright`（浏览器用系统 Chrome，不需要 `playwright install`）。

## 出问题先看这里

| 现象 | 原因 | 怎么办 |
|---|---|---|
| 弹「登录失效」 | 某个账号凭证过期 | 重新登录，覆盖对应的 token 文件 |
| 日志写「已有抢场进程在运行」 | 已经有一个在跑 | 不要重复启动，等它结束 |
| 一单没抢到 | 窗口被抢空，或到 18:10 都没有余量 | 看 `run.log` 最后几行；这是正常结果 |
| 弹「账号停用」 | 服务端说这个账号不能再订 | 那个账号今晚退出，其余账号继续 |

## 想改规则

- 排序、退路、失败处理、停止条件：`work/booking/SPEC.md`。
- 接口路径和参数：见 `work/booking/grab.py` 和 `work/app/android/` 源码里的接口常量。
- 为什么这么设计：`docs/adr/`。

## 仓库里还有什么

- `work/booking/`：抢场脚本、规格、单测（`cd work/booking && python3 -m unittest`）。
- `work/app/android/`：安卓 App 源码、构建配置和发布说明（`work/app/android/README.md`）。
- `.claude/skills/verify-badminton/`：在模拟器上验证安卓 App 的自动化技能。
- `docs/`、`GLOSSARY.md`、`CODING_STANDARDS.md`：决策记录和术语。
