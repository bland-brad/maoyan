# 09 · 用 JWT 识别当前观众

[全书目录](README.md) · [上一章](08-register.md) · [下一章](10-seats.md)

**本章结果**　服务端只信任验证通过的登录身份。你能用同一个 `/api/me` 接口分别得到 401 和自己的积分。第 8 章注册逻辑保持不变。

## 1. 追踪一次有身份的请求

**认证**回答“现在请求的人是谁”，**授权**回答“这个人能否操作这笔订单”。本章先做认证。第 12、13 章会在更新订单时加上 `account=?`，把授权落实到具体记录上。

原版 [api.ts](../_references/Maoyan-Movie-System/frontend/src/lib/api.ts) 的 `attachToken` 从客户端存储中取令牌，放进 `Authorization` 请求头。[WebMvcConfig.java](../_references/Maoyan-Movie-System/backend/provider/src/main/java/com/maoyan/provider/config/WebMvcConfig.java) 指定要保护的路径。[JwtAuthInterceptor.java](../_references/Maoyan-Movie-System/backend/provider/src/main/java/com/maoyan/provider/interceptor/JwtAuthInterceptor.java) 的 `preHandle` 通过 [JwtUtil.java](../_references/Maoyan-Movie-System/backend/common/src/main/java/com/maoyan/common/utils/JwtUtil.java) 校验后，将用户编号放在请求属性里。客户端提交的订单编号只说明它想操作哪一笔，服务端还要核对所有者。

学习版用账号作为 JWT 的 `subject`。用户名在这里不能修改。令牌有签名和过期时间，载荷里不要放密码。密钥由 JJWT 在启动时生成，保存在内存里，重启后旧令牌自然失效。浏览器把令牌放在当前标签页的 `sessionStorage`，方便用两个独立窗口练习。此做法仅供本机示范，页面脚本可读取令牌。不要把令牌放进 URL 或截图。

## 2. 校验密码后签发令牌

**新建** `backend/src/main/java/lab/ticket/Tokens.java`

```java
package lab.ticket;

import io.jsonwebtoken.Jwts;
import javax.crypto.SecretKey;
import java.time.Instant;
import java.util.Date;
import org.springframework.stereotype.Component;

@Component
public class Tokens {
    private final SecretKey key = Jwts.SIG.HS256.key().build();

    public String issue(String account) {
        Instant now = Instant.now();
        return Jwts.builder().subject(account).issuedAt(Date.from(now))
            .expiration(Date.from(now.plusSeconds(3600))).signWith(key).compact();
    }

    public String read(String token) {
        return Jwts.parser().verifyWith(key).build()
            .parseSignedClaims(token).getPayload().getSubject();
    }
}
```

**新建** `backend/src/main/java/lab/ticket/LoginController.java`

```java
package lab.ticket;

import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.UNAUTHORIZED;

@RestController
public class LoginController {
    private final JdbcTemplate db;
    private final Tokens tokens;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    public LoginController(JdbcTemplate db, Tokens tokens) {
        this.db = db;
        this.tokens = tokens;
    }

    @PostMapping("/api/login")
    public Map<String,String> login(@RequestBody RegisterController.Form form) {
        var hashes = db.queryForList(
            "SELECT pwd_hash FROM viewer WHERE account=?", String.class, form.account());
        if (hashes.isEmpty() || form.password() == null ||
            !encoder.matches(form.password(), hashes.get(0))) {
            throw new ResponseStatusException(UNAUTHORIZED);
        }
        return Map.of("token", tokens.issue(form.account()));
    }

    @GetMapping("/api/me")
    public Map<String,Object> me(@RequestAttribute("viewer") String name) {
        int points = db.queryForObject(
            "SELECT points FROM viewer WHERE account=?", Integer.class, name);
        return Map.of("account", name, "points", points);
    }
}
```

登录接口复用上一章的表单。`matches` 取刚输入的密码和已存储的散列进行校验。`me` 每次查数据库的最新积分，避免支付后继续显示签发令牌时的旧值。

## 3. 在进入业务方法前拦截

**新建** `backend/src/main/java/lab/ticket/WebConfig.java`

```java
package lab.ticket;

import io.jsonwebtoken.JwtException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.*;

@Configuration
public class WebConfig implements WebMvcConfigurer {
    private final Tokens tokens;
    public WebConfig(Tokens tokens) { this.tokens = tokens; }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new HandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest req, HttpServletResponse res,
                                     Object handler) {
                String header = req.getHeader("Authorization");
                if (header != null && header.startsWith("Bearer ")) {
                    try {
                        req.setAttribute("viewer", tokens.read(header.substring(7)));
                        return true;
                    } catch (JwtException | IllegalArgumentException invalid) {
                        // 签名错误、过期或空令牌，走下面的 401 分支。
                    }
                }
                res.setStatus(401);
                return false;
            }
        }).addPathPatterns("/api/**")
          .excludePathPatterns("/api/register", "/api/login", "/api/seat/layout");
    }
}
```

`Bearer ` 最后有一个空格，共 7 个字符。`@RequestAttribute("viewer")` 读取的是拦截器刚写入的属性。`/ajax/**` 不在这个范围，未来的 `/api/seat/lock` 在范围内。这里只示范 MVC 请求如何传递身份，正式应用还需完整的安全过滤和授权配置。

## 4. 登录与查询账户

**替换** `frontend/app/http.ts`

```ts
export async function api<T>(path: string, body?: unknown): Promise<T> {
  const headers: Record<string, string> = {}
  if (body !== undefined) headers['Content-Type'] = 'application/json'
  const token = sessionStorage.getItem('ticket')
  if (token && path.startsWith('/api/')) headers.Authorization = 'Bearer ' + token
  const res = await fetch(path, {
    method: body === undefined ? 'GET' : 'POST',
    headers, body: JSON.stringify(body), cache: 'no-store'
  })
  if (!res.ok) throw new Error('请求失败 ' + res.status + ' · ' + path)
  return res.json()
}
```

**新建** `frontend/app/login/page.tsx`

```tsx
'use client'
import { useState, type FormEvent } from 'react'
import { api } from '../http'

export default function Login() {
  const [note, setNote] = useState('')
  async function me() {
    try {
      const u = await api<{account: string, points: number}>('/api/me')
      setNote(u.account + ' · ' + u.points + ' 积分')
    } catch (e) { setNote(String(e)) }
  }
  async function login(e: FormEvent<HTMLFormElement>) {
    e.preventDefault()
    const form = new FormData(e.currentTarget)
    sessionStorage.removeItem('ticket')
    try {
      const r = await api<{token: string}>('/api/login', {
        account: form.get('account'), password: form.get('password')
      })
      sessionStorage.setItem('ticket', r.token)
      await me()
    } catch (e) { setNote(String(e)) }
  }
  return <>
    <h1>登录与账户</h1>
    <form onSubmit={login}>
      <input name="account" aria-label="账号" placeholder="账号" required />
      <input type="password" name="password" aria-label="密码" placeholder="练习密码" required />
      <button>登录</button>
    </form>
    <p role="status">{note}</p>
    <nav>
      <button onClick={me}>查积分</button>
      <button onClick={() => { sessionStorage.removeItem('ticket'); setNote('已退出') }}>退出</button>
      <a href="/">去选电影</a>
    </nav>
  </>
}
```

`sessionStorage` 是浏览器对象，`api` 在挂载后或点击时才调用。退出会删除当前标签页的令牌副本，已签发的令牌在过期前仍可能有效。

## 5. 验证

重启 A，执行 [第 8 章末尾的注册命令](08-register.md)。在 C 运行 `curl -i http://127.0.0.1:8091/api/me`，应为 401。在 [登录页](http://127.0.0.1:3100/login) 用 `reader_a` 登录，应显示 500 积分。在同一标签页先回首页再回来，点“查积分”仍有值。退出再点，应出现 401。

**常见卡点**　登录返回 200 但查询为 401，检查请求头是否有 `Bearer `，浏览器是否一直用 `127.0.0.1:3100`，以及后端是否刚重启。不要混用 `localhost` 和 `127.0.0.1`。

**练习**　给 `preHandle` 打断点，比较打开首页和点击“查积分”时的调用次数。再用独立隐私窗口登录 `reader_b`，两个窗口应能显示不同账号。

<details>
<summary>做完再看 · 自测提示</summary>

首页的热映接口以 `/ajax` 开头，不经过这个拦截器。查积分走 `/api/me`，登录成功后的自动查询也算一次。只统计手动点击时，先等自动查询结束再清空 Network 记录。

</details>

---

下一章 · [从场次生成座位图](10-seats.md)
