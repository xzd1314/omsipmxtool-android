# 授权服务部署（Cloudflare 免费额度）

> 不要把我拉进你的账号，也不要把 API Token 发在聊天里。下面的命令你自己在电脑上跑，2 分钟完成。

## 1. 建库、建 Worker

```bash
npm i -g wrangler            # 一次即可
wrangler login               # 浏览器点一下授权

cd server
wrangler d1 create omsimod   # 把输出的 database_id 填进 wrangler.toml
wrangler d1 execute omsimod --remote --file=./schema.sql
```

## 2. 放两个密钥（不要写进仓库）

```bash
# 管理密钥：自己生成一串随机字符
openssl rand -hex 24

wrangler secret put ADMIN_TOKEN            # 粘贴上面那串
wrangler secret put LICENSE_PUBLIC_KEY     # 粘贴 licensing/public-key.b64 的内容
```

## 3. 发布

```bash
wrangler deploy
# 得到 https://omsimod-license.<你的子域>.workers.dev
curl https://omsimod-license.<子域>.workers.dev/health
```

## 4. 签发并登记一张码

```bash
python3 tools/license-tool.py --device <用户的12位设备码> --uses 2 --days 365
# 复制输出的 code，再执行脚本打印的 curl 命令登记到 D1：
curl -s -X POST https://<你的域名>/register \
  -H "x-admin-token: <ADMIN_TOKEN>" \
  -H "content-type: application/json" \
  -d '{"code":"<激活码>"}'
```

## 接口

| 方法 | 路径 | 用途 |
| --- | --- | --- |
| GET | `/health` | 存活检查 |
| POST | `/register` | 管理端登记激活码（需 `x-admin-token`） |
| POST | `/consume` | 客户端消耗一次，返回 `left` |
| GET | `/status?code=...` | 查剩余次数 |

`/consume` 用 `UPDATE ... WHERE used < total` 的原子条件更新，同一张码并发请求也不会超卖。

## 客户端怎么接（下一步）

- 转换前先读本地账本；联网时调 `/consume`，失败且剩余为 0 就提示购买。
- 断网时本地先扣 1，记 `pending`，下次联网补报；服务端为准，防止刷本地文件。
- 设备码不变；同一张码重复输入不重置次数。

## 提醒

- 私钥只在你电脑 `licensing/private-key.pem`，**永远不要**放进 Worker、仓库或 APK。
- 免费额度：Workers 10 万请求/天、D1 10 万行写入/天，够卖很久；KV 免费只有 1 千写/天，别用 KV 记账。
- AGPL 仍要求向拿到 APK 的人提供本应用源码；这套授权是防滥用，不是防破解。