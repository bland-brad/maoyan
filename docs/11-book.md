# 11 · 锁一个座位，生成一笔订单

[全书目录](README.md) · [上一章](10-seats.md) · [下一章](12-pay.md)

**本章结果**　提交场次、排、列，获得一笔待支付订单。重复占同一座位返回 409，库存只减一次。第 10 章的两张表必须已存在。

## 1. 按发生顺序读原项目

[SeatController.java](../_references/Maoyan-Movie-System/backend/provider/src/main/java/com/maoyan/provider/controller/SeatController.java) 的 `POST /api/seat/lock` 调用 [SeatService.java](../_references/Maoyan-Movie-System/backend/service/src/main/java/com/maoyan/service/SeatService.java) 的 `lockSeatsAndCreateOrder`。它尝试排队校验、Redis 锁，随后在 `createOrderInTransaction` 扣库存、写占座记录、建单、写事件。注意锁座成功的响应已经有订单号，页面不必再请求一次创建订单。

学习版先练习单座、单库事务。`seat_claim` 引用订单号，因此我们先插订单，再插占用。两者都在一次事务里。暂不自动超时，未支付的座位需要在第 13 章手动取消，或通过重启清空练习数据。

| 要保护的条件 | 哪一行代码负责 | 失败后要看到什么 |
|---|---|---|
| 余票够，读到的版本仍有效 | 带 `remaining` 和 `version` 的 UPDATE | 影响 0 行，提示刷新 |
| 同场同座只能被占一次 | `seat_claim` 的联合主键 | 重复插入被拒绝 |
| 扣库存、建单、占座一起生效 | `@Transactional` | 最后一步失败时前两步回滚 |

## 2. 把请求转换成下单参数

例如，在 101 场点第 1 排第 2 座，页面将向 `POST /api/seat/lock` 发送 `{"scheduleId":101,"row":1,"col":2}`。成功响应里有 `orderNo`、`cost` 和 `state`。请求里的三个数字没有一个能证明是谁在买票，所以控制器还要向拦截器取身份。

**新建** `backend/src/main/java/lab/ticket/BookingController.java`

```java
package lab.ticket;

import org.springframework.web.bind.annotation.*;

@RestController
public class BookingController {
    private final BookingService service;
    public BookingController(BookingService service) { this.service = service; }

    public record Pick(long scheduleId, int row, int col) {}

    @PostMapping("/api/seat/lock")
    public BookingService.Created lock(@RequestAttribute("viewer") String viewer,
                                       @RequestBody Pick pick) {
        return service.book(viewer, pick);
    }
}
```

用户名来自第 9 章的拦截器，价格来自场次表。请求只提供场次编号和坐标。`row`、`col` 都从 1 开始。

## 3. 把必须一起成功的操作放进一个公共方法

**新建** `backend/src/main/java/lab/ticket/BookingService.java`

```java
package lab.ticket;

import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@Service
public class BookingService {
    private final JdbcTemplate db;
    public BookingService(JdbcTemplate db) { this.db = db; }
    private record Stock(int price, int version) {}
    public record Created(String orderNo, int cost, String state) {}

    @Transactional
    public Created book(String viewer, BookingController.Pick p) {
        long id = p.scheduleId();
        if (p.row() < 1 || p.row() > 2 || p.col() < 1 || p.col() > 3) {
            throw new ResponseStatusException(BAD_REQUEST, "座位越界");
        }
        var rows = db.query("""
            SELECT price,version FROM screening WHERE id=? AND show_day>=CURRENT_DATE
            """, (rs,i) -> new Stock(rs.getInt(1), rs.getInt(2)), id);
        if (rows.isEmpty()) throw new ResponseStatusException(NOT_FOUND);
        Stock stock = rows.get(0);

        int changed = db.update("""
            UPDATE screening SET remaining=remaining-1, version=version+1
            WHERE id=? AND remaining>0 AND version=?
            """, id, stock.version());
        if (changed != 1) throw new ResponseStatusException(CONFLICT, "请刷新场次");

        String no = UUID.randomUUID().toString();
        db.update("""
            INSERT INTO booking(order_no,account,screening_id,row_no,col_no,cost,state)
            VALUES(?,?,?,?,?,?,'PENDING')
            """, no, viewer, id, p.row(), p.col(), stock.price());
        try {
            db.update("""
                INSERT INTO seat_claim(screening_id,row_no,col_no,order_no)
                VALUES(?,?,?,?)
                """, id, p.row(), p.col(), no);
        } catch (DuplicateKeyException ex) {
            throw new ResponseStatusException(CONFLICT, "座位已被占用", ex);
        }
        return new Created(no, stock.price(), "PENDING");
    }
}
```

`version` 就像场次的修订号。两人都读到 0，第一个人成功后版本变成 1，第二个按版本 0 更新会失败。即使第二个人稍后读到了版本 1，他仍不能重复占座，最后一道检查是联合主键。不同座位也可能遇到同场版本冲突，刷新后再选。

这里由 Controller 调用另一个 Spring Bean 的公共事务方法。`ResponseStatusException` 属于运行时异常，抛出方法时会触发默认回滚。若把异常吃掉再正常返回“失败”，之前写入的库存与订单就可能提交。可对照 [Spring 事务回滚规则](https://docs.spring.io/spring-framework/reference/data-access/transaction/declarative/rolling-back.html)。

## 4. 只有点确认才提交

**替换** `frontend/app/seat/[id]/Confirm.tsx`

```tsx
'use client'
import { useState } from 'react'
import { api } from '../../http'

type Pick = {scheduleId: number, row: number, col: number}
type Created = {orderNo: string, cost: number, state: string}

export default function Confirm(p: Pick) {
  const [busy, setBusy] = useState(false)
  const [order, setOrder] = useState<Created | null>(null)
  const [error, setError] = useState('')
  async function book() {
    setBusy(true)
    setError('')
    try { setOrder(await api<Created>('/api/seat/lock', p)) }
    catch (e) { setError(String(e) + '，401 请登录，409 请刷新重选') }
    finally { setBusy(false) }
  }
  if (order) return <article>
    <p>待支付 · {order.cost} 积分</p>
    <small>{order.orderNo}</small>
    <a href="/orders">查看我的订单</a>
  </article>
  return <>
    <button disabled={busy} onClick={book}>确认锁座</button>
    {error && <p role="alert">{error}</p>}
  </>
}
```

禁用按钮能减少误点。另一个浏览器仍可提交，最终由数据库判断。成功后本页的座位图是之前读到的快照，刷新后才能看到“已锁”。订单页下一章完成。

## 5. 先做一次顺序冲突

重启 A，按 [第 8 章](08-register.md) 注册。两个窗口分别登录 A、B，**都先打开** 101 场 1 排 1 座。A 先确认，应看到订单号和 40 积分。B 用还未刷新的页面确认同一座位，应看到 409。第 14 章再做真正并发的实验。

```sql
SELECT remaining,version FROM screening WHERE id=101;
SELECT order_no,account,state FROM booking WHERE screening_id=101;
SELECT * FROM seat_claim WHERE screening_id=101;
```

从新库开始，预期为 5 张余票、版本 1、一笔 A 的 `PENDING` 订单、一条占用。B 的失败没有留下第二笔订单。

**常见卡点**　若两个窗口都是 401，后端重启后需要重新注册登录。若 B 页面已经灰掉，说明它读到最新数据，重新选择空座并让两端先加载再提交。

**练习**　在 `seat_claim` 插入前打断点，看 B 的 `changed` 是否为 1。返回 409 后再执行上面的查询，解释临时扣掉的那张票为什么回来了。

<details>
<summary>做完再看 · 自测提示</summary>

B 在 A 提交后才请求，它可能成功扣减余票并暂时插入订单，随后在联合主键处失败。异常离开事务方法后，库存、版本和新订单一起回滚。因此 `changed=1` 和最终库存未变可以同时成立。

</details>

---

下一章 · [用积分支付，防止重复扣款](12-pay.md)
