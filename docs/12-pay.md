# 12 · 用积分支付，防止重复扣款

[全书目录](README.md) · [上一章](11-book.md) · [下一章](13-cancel.md)

**本章结果**　从“我的订单”用积分支付。101 场的一张票花 40 分，余额从 500 变成 460。重复发送支付请求也只扣一次。

## 1. 先看谁决定金额

原版 [app/payment/page.tsx](../_references/Maoyan-Movie-System/frontend/src/app/payment/page.tsx) 用订单号查详情，再调 `payOrder`。[PaymentService.java](../_references/Maoyan-Movie-System/backend/service/src/main/java/com/maoyan/service/PaymentService.java) 检查订单归属、状态、过期时间和锁座记录，将票价取整后扣积分，更新状态并写已售明细。[OrderMapper.java](../_references/Maoyan-Movie-System/backend/dao/src/main/java/com/maoyan/dao/mapper/OrderMapper.java) 的 `markOrderPaid` 在 SQL 中检查待支付状态，确保同一笔订单只能成功转换一次。

学习版的票价已经是整数积分。接口只要订单号，账号来自拦截器，金额来自订单快照。先抢占这次状态变更，再扣积分。如果积分不足，抛出异常会把刚才的状态变更也撤回。我们复用 `seat_claim` 表示已售，查询时联接 `booking.state`，不额外复制一份已售记录。

## 2. 用一个带条件的 UPDATE 决定谁能继续

**新建** `backend/src/main/java/lab/ticket/PaymentService.java`

```java
package lab.ticket;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.CONFLICT;

@Service
public class PaymentService {
    private final JdbcTemplate db;
    public PaymentService(JdbcTemplate db) { this.db = db; }

    @Transactional
    public void pay(String name, String no) {
        int won = db.update("""
            UPDATE booking SET state='PAID'
            WHERE order_no=? AND account=? AND state='PENDING'
              AND EXISTS (SELECT 1 FROM seat_claim WHERE order_no=?)
            """, no, name, no);
        if (won != 1) throw new ResponseStatusException(CONFLICT, "订单不可支付");

        int cost = db.queryForObject(
            "SELECT cost FROM booking WHERE order_no=?", Integer.class, no);
        int debited = db.update("""
            UPDATE viewer SET points=points-?
            WHERE account=? AND points>=?
            """, cost, name, cost);
        if (debited != 1) throw new ResponseStatusException(CONFLICT, "积分不足");
    }
}
```

如果先在 Java 里读出 500，再执行 `SET points=460`，另一笔订单可能也读到 500。上面用数据库里的当前值做减法，并在同一条 SQL 检查余额。订单检查防同单重复支付，积分检查防多笔订单共同花超余额。

## 3. 返回我的订单

**新建** `backend/src/main/java/lab/ticket/OrderController.java`

```java
package lab.ticket;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

@RestController
public class OrderController {
    private final JdbcTemplate db;
    private final PaymentService payments;
    public OrderController(JdbcTemplate db, PaymentService payments) {
        this.db = db;
        this.payments = payments;
    }

    public record Item(String orderNo, long scheduleId, int row, int col,
                       int cost, String state) {}
    public record Payment(String orderNo) {}

    @GetMapping("/api/order/list")
    public List<Item> list(@RequestAttribute("viewer") String name) {
        return db.query("""
            SELECT order_no,screening_id,row_no,col_no,cost,state
            FROM booking WHERE account=? ORDER BY created_at DESC,order_no
            """, (rs,i) -> new Item(rs.getString(1), rs.getLong(2),
                rs.getInt(3), rs.getInt(4), rs.getInt(5), rs.getString(6)), name);
    }

    @PostMapping("/api/payment/pay")
    public Map<String,String> pay(@RequestAttribute("viewer") String name,
                                  @RequestBody Payment request) {
        payments.pay(name, request.orderNo());
        return Map.of("state", "PAID");
    }
}
```

学习版 `POST /api/payment/pay` 的请求体是 `{"orderNo":"刚拿到的订单号"}`。原版 [api.ts](../_references/Maoyan-Movie-System/frontend/src/lib/api.ts) 使用查询参数。拿本书的请求测试时，认准 8091 端口。

## 4. 把支付结果画在订单页

先留出取消操作的位置。React 组件返回 `null` 表示这个位置暂时不绘制元素。

**新建** `frontend/app/orders/Cancel.tsx`

```tsx
export default function Cancel(props: {orderNo: string, reload: () => void}) {
  return null
}
```

**新建** `frontend/app/orders/page.tsx`

```tsx
'use client'
import { useState, useEffect } from 'react'
import { api } from '../http'
import Cancel from './Cancel'

type Item = {orderNo: string, scheduleId: number, row: number, col: number,
             cost: number, state: 'PENDING' | 'PAID' | 'CANCELLED'}
const label = {PENDING: '待支付', PAID: '已支付', CANCELLED: '已取消'}

export default function Orders() {
  const [items, setItems] = useState<Item[] | null>(null)
  const [error, setError] = useState('')
  async function load() {
    setError('')
    try { setItems(await api<Item[]>('/api/order/list')) }
    catch (e) { setError(String(e)) }
  }
  useEffect(() => { void load() }, [])
  async function pay(no: string) {
    try {
      await api('/api/payment/pay', {orderNo: no})
      await load()
    } catch (e) { setError(String(e) + '，请刷新核对订单状态和积分') }
  }
  return <>
    <h1>我的订单</h1>
    {error && <p role="alert">{error}</p>}
    {items?.length === 0 && <p>暂无订单</p>}
    {items?.map(o => <article key={o.orderNo}>
      <small>{o.orderNo}</small>
      <p>场次 {o.scheduleId} · {o.row} 排 {o.col} 座 · {o.cost} 积分 · {label[o.state]}</p>
      {o.state === 'PENDING' && <nav>
        <button onClick={() => pay(o.orderNo)}>积分支付</button>
        <Cancel orderNo={o.orderNo} reload={load} />
      </nav>}
    </article>)}
  </>
}
```

**替换** `frontend/app/layout.tsx`

```tsx
import './style.css'

export default function Layout({ children }: { children: React.ReactNode }) {
  return <html lang="zh-CN"><body>
    <header>
      <a href="/">光影影院</a>
      <a href="/register">注册</a>
      <a href="/login">登录与账户</a>
      <a href="/orders">我的订单</a>
    </header>
    <main>{children}</main>
  </body></html>
}
```

## 5. 用一次失败检查回滚

1. 重启 A，按 [第 8 章](08-register.md) 重新注册，登录 `reader_a`，预订 101 场 1 排 1 座。进入 [我的订单](http://127.0.0.1:3100/orders)。
2. 在 H2 控制台执行 `UPDATE viewer SET points=10 WHERE account='reader_a';`。点“积分支付”，应看到 409。刷新，订单仍为待支付。执行下面的查询确认积分仍为 10。
3. 用同样的 UPDATE 把余额改回 500，重新支付。预期“已支付”，余额 460。重新打开 101 场，该座位标为“已售”，剩余座位仍为 5，因为锁座时已经扣过库存。

```sql
SELECT b.order_no,b.state,v.points,s.remaining
FROM booking b JOIN viewer v ON b.account=v.account
JOIN screening s ON s.id=b.screening_id
WHERE b.account='reader_a';
```

**常见卡点**　主线里积分不足和订单状态冲突都会得到 409。先查 `booking.state`，再查 `viewer.points`。线上系统可以用不同业务错误码提供更细的提示。

**练习**　切到 B 的窗口查看自己的订单列表，应找不到 A 的订单。第 14 章用脚本重放支付，验证即使绕开页面按钮也不会再次扣款。

<details>
<summary>做完再看 · 自测提示</summary>

列表查询用当前令牌关联的账号筛选记录。支付接口还会再检查一次账号。只在列表中隐藏他人订单，并不足以保护写操作。

</details>

---

下一章 · [取消待支付订单并释放座位](13-cancel.md)
