# Cloudflare 激活服务器

本目录包含跳一跳助手的一次性设备绑定激活服务：Cloudflare Worker 提供 HTTPS API，D1 保存激活码哈希和设备绑定状态。

## 关键文件

- `src/index.js`：激活接口。
- `schema.sql`：D1 表结构。
- `private/activation_codes.sql`：100 条激活码哈希，仅用于首次导入。
- `private/code_pepper.txt`：计算激活码哈希的服务器密钥，必须保密。
- `private/activation_codes.txt`：与 Word 相同的明文激活码，必须保密。

## 管理命令

查看使用状态：

```powershell
npx wrangler d1 execute wechat-jump-activation --remote --command "SELECT serial, device_hash, activated_at, disabled FROM activation_codes ORDER BY serial"
```

解绑某一序号（示例为 12）：

```powershell
npx wrangler d1 execute wechat-jump-activation --remote --command "UPDATE activation_codes SET device_hash=NULL, receipt=NULL, activated_at=NULL, last_seen_at=NULL, app_version=NULL WHERE serial=12"
```

停用某一序号：

```powershell
npx wrangler d1 execute wechat-jump-activation --remote --command "UPDATE activation_codes SET disabled=1 WHERE serial=12"
```
