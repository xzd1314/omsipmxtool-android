-- Cloudflare D1 schema for omsipmxtool 手机版授权台账
-- 部署：wrangler d1 execute omsimod --remote --file=./schema.sql

CREATE TABLE IF NOT EXISTS licenses (
  serial  TEXT PRIMARY KEY,          -- 激活码里的流水号
  device  TEXT NOT NULL,             -- 设备码，any 表示不绑定
  total   INTEGER NOT NULL,          -- 本码可用次数
  used    INTEGER NOT NULL DEFAULT 0,
  exp     INTEGER NOT NULL DEFAULT 0,-- 过期时间戳（秒），0 表示永久
  plan    TEXT NOT NULL DEFAULT 'pro',
  created INTEGER NOT NULL,
  note    TEXT
);

CREATE INDEX IF NOT EXISTS idx_licenses_device ON licenses(device);

-- 手工记录卖出的订单（可选）
CREATE TABLE IF NOT EXISTS orders (
  id      INTEGER PRIMARY KEY AUTOINCREMENT,
  device  TEXT NOT NULL,
  serial  TEXT NOT NULL,
  paid    INTEGER NOT NULL DEFAULT 0,
  created INTEGER NOT NULL,
  note    TEXT
);