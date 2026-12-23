# 08 · 注册两个观众账号

[全书目录](README.md) · [上一章](07-shows.md) · [下一章](09-login.md)

**本章结果**　能在网页注册两个账号，每人初始 500 积分。重复注册时看到 409，数据库里仍然只有一行。先确认第 7 章排片正常。

## 1. 为什么用户名需要数据库约束

从 [AuthController.java](../_references/Maoyan-Movie-System/backend/provider/src/main/java/com/maoyan/provider/controller/AuthController.java) 进入 [UserService.java](../_references/Maoyan-Movie-System/backend/service/src/main/java/com/maoyan/service/UserService.java) 的 `register`，找到邀请码、账号检查、密码处理和初始积分。[PasswordUtil.java](../_references/Maoyan-Movie-System/backend/common/src/main/java/com/maoyan/common/utils/PasswordUtil.java) 调用 BCrypt。原版注册成功就返回令牌。学习版省略邀请码，把登录拆到下一章，先把“写入用户”单独练好。

设 A、B 同时检查同一个账号，二者都可能读到“还没人用”。用主键表达“一个账号只允许一行”，让数据库在写入时作最终判断。后面的座位防重会复用这个思路。

**追加** `backend/src/main/resources/schema.sql`

```sql
CREATE TABLE viewer (
  account VARCHAR(24) PRIMARY KEY,
  pwd_hash VARCHAR(100) NOT NULL,
  points INT NOT NULL DEFAULT 500 CHECK (points >= 0)
);
```

## 2. 只接收账号和练习密码

**新建** `backend/src/main/java/lab/ticket/RegisterController.java`

```java
package lab.ticket;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class RegisterController {
    private final JdbcTemplate db;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
    public RegisterController(JdbcTemplate db) { this.db = db; }

    public record Form(String account, String password) {}

    @PostMapping("/api/register")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, String> register(@RequestBody Form form) {
        String name = form.account();
        String pwd = form.password();
        if (name == null || !name.matches("[a-z0-9_]{3,24}") ||
            pwd == null || pwd.isBlank() || pwd.length() < 8 ||
            pwd.getBytes(StandardCharsets.UTF_8).length > 64) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        try {
            db.update("INSERT INTO viewer(account,pwd_hash) VALUES(?,?)",
                      name, encoder.encode(pwd));
        } catch (DuplicateKeyException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "账号已存在");
        }
        return Map.of("account", name);
    }
}
```

`@RequestBody` 把请求中的 JSON 转成 `Form`。表单里没有积分字段，初始值由数据库决定。这里只接收 3 到 24 个小写字母、数字或下划线，密码至少 8 个字符且不超过 64 个 UTF-8 字节。使用本地练习专用密码。服务端保存单向散列，验证用 `matches`，响应也不传回散列。参阅 [Spring Security 的密码存储说明](https://docs.spring.io/spring-security/reference/features/authentication/password-storage.html)。

## 3. 给表单加一个提交动作

**替换** `frontend/app/layout.tsx`

```tsx
import './style.css'

export default function Layout({ children }: { children: React.ReactNode }) {
  return <html lang="zh-CN"><body>
    <header>
      <a href="/">光影影院</a>
      <a href="/register">注册</a>
      <a href="/login">登录与账户</a>
    </header>
    <main>{children}</main>
  </body></html>
}
```

**新建** `frontend/app/register/page.tsx`

```tsx
'use client'
import { useState, type FormEvent } from 'react'
import { api } from '../http'

export default function Register() {
  const [note, setNote] = useState('')
  async function submit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault()
    const form = new FormData(e.currentTarget)
    try {
      const user = await api<{account: string}>('/api/register', {
        account: form.get('account'), password: form.get('password')
      })
      setNote(user.account + ' 注册成功，请登录')
    } catch (e) { setNote(String(e)) }
  }
  return <>
    <h1>注册观众账号</h1>
    <form onSubmit={submit}>
      <input name="account" aria-label="账号" placeholder="账号" required />
      <input type="password" name="password" aria-label="密码" placeholder="练习密码" required />
      <button>注册账号</button>
    </form>
    <p role="status">{note}</p>
  </>
}
```

`preventDefault` 阻止表单提交后整页刷新。重启 A，打开 [注册页](http://127.0.0.1:3100/register)。先注册 `reader_a`，再注册 `reader_b`，本地练习密码都用 `TicketLab42!`。第 9 章才接通登录链接。

## 4. 验证与恢复

在 H2 控制台执行 `SELECT account,points,LENGTH(pwd_hash) FROM viewer;`。两行积分都为 500，密码列长度不等于输入的长度。用相同账号再注册一次，Network 应显示 409。若是 400，检查账号字符、密码长度及 `Content-Type`。

**以后每次重启后端**，账户都会消失。可以再填两次表单，也可以在 C 运行下面这个可重复使用的命令。首次返回 201，已经存在时返回 409。若已有账号使用不同密码，这条命令不会改掉密码。

```bash
for name in reader_a reader_b; do
  curl -sS -w ' HTTP %{http_code}\n' http://127.0.0.1:8091/api/register \
    -H 'Content-Type: application/json' \
    -d '{"account":"'"$name"'","password":"TicketLab42!"}'
done
```

**练习**　分别提交大写账号、短密码、已存在账号。在 Network 里比较三次响应，哪一次已经走到了数据库？

<details>
<summary>做完再看 · 自测提示</summary>

前两种输入在参数检查时返回 400。重复账号通过参数检查，在数据库插入阶段触发唯一约束，返回 409。给 `db.update` 加断点就能验证。

</details>

---

下一章 · [用 JWT 识别当前观众](09-login.md)
