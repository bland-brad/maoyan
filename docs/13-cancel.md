# 13 · 取消待支付订单并释放座位

[全书目录](README.md) · [上一章](12-pay.md) · [下一章](14-race.md)

**本章结果**　A 占住座位，B 无法下单。A 取消后，B 重新选择同一座位可以成功。已支付订单不允许走取消路径。

## 1. 先画出允许的变化

```text
                         ┌─ 积分支付成功 → PAID       保留占用，积分扣一次
锁座并建单 → PENDING ────┤
                         └─ 取消成功     → CANCELLED  删除占用，归还一张票
```

看 [app/orders/page.tsx](../_references/Maoyan-Movie-System/frontend/src/app/orders/page.tsx)、[OrderService.java](../_references/Maoyan-Movie-System/backend/service/src/main/java/com/maoyan/service/OrderService.java) 的 `cancelOrder` 和 `closePendingOrder`。原版先检查所有者和待支付状态，再更新订单、释放锁、恢复库存并记录事件。`cancelExpiredOrders` 定时扫描过期订单，也会走关闭逻辑。学习版只实现手动取消。退款需要单独的业务规则，不能把已支付订单直接改成已取消。

## 2. 让取消和支付争夺同一个状态

**新建** `backend/src/main/java/lab/ticket/CancelService.java`

```java
package lab.ticket;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.CONFLICT;

@Service
public class CancelService {
    private final JdbcTemplate db;
    public CancelService(JdbcTemplate db) { this.db = db; }

    @Transactional
    public void cancel(String viewer, String no) {
        int changed = db.update("""
            UPDATE booking SET state='CANCELLED'
            WHERE order_no=? AND account=? AND state='PENDING'
            """, no, viewer);
        if (changed != 1) throw new ResponseStatusException(CONFLICT, "订单不可取消");

        // 只释放这一笔订单的占用，避免误删后来者。
        int removed = db.update("DELETE FROM seat_claim WHERE order_no=?", no);
        if (removed != 1) throw new ResponseStatusException(CONFLICT, "占用记录异常");
        int restored = db.update("""
            UPDATE screening SET remaining=remaining+1, version=version+1
            WHERE id=(SELECT screening_id FROM booking WHERE order_no=?)
              AND remaining<6
            """, no);
        if (restored != 1) throw new ResponseStatusException(CONFLICT, "库存异常");
    }
}
```

支付和取消都要求 `state='PENDING'`，成功的一方会改变状态，另一方的条件就不再成立。删除时按订单号匹配，保留 `booking` 里的原始坐标供查历史。六座上限来自第 7 章的固定影厅，若以后有不同厅型，需要把容量放进厅或场次表。

**新建** `backend/src/main/java/lab/ticket/CancelController.java`

```java
package lab.ticket;

import java.util.Map;
import org.springframework.web.bind.annotation.*;

@RestController
public class CancelController {
    private final CancelService cancellations;
    public CancelController(CancelService cancellations) {
        this.cancellations = cancellations;
    }

    @PostMapping("/api/order/cancel/{no}")
    public Map<String,String> cancel(@RequestAttribute("viewer") String viewer,
                                     @PathVariable("no") String no) {
        cancellations.cancel(viewer, no);
        return Map.of("state", "CANCELLED");
    }
}
```

`@PathVariable` 从 URL 的一段提取订单号。比较第 6 章的 `@RequestParam` 和第 11 章的 `@RequestBody`，三者的区别在输入从哪里来。

## 3. 接通取消按钮

**替换** `frontend/app/orders/Cancel.tsx`

```tsx
'use client'
import { useState } from 'react'
import { api } from '../http'

export default function Cancel({orderNo, reload}: {orderNo: string, reload: () => void}) {
  const [error, setError] = useState('')
  async function cancel() {
    try {
      await api('/api/order/cancel/' + encodeURIComponent(orderNo), {})
      reload()
    } catch (e) { setError(String(e) + '，请刷新订单列表') }
  }
  return <>
    <button onClick={cancel}>取消订单</button>
    {error && <span role="alert">{error}</span>}
  </>
}
```

这里传 `{}` 让第 9 章的 `api` 选择 POST，订单号已放在路径中。`reload` 是父组件传来的函数，操作成功后重查列表。

## 4. 两个窗口交替验证

重启 A 并重新注册两人。用普通窗口和隐私窗口分别登录两个账号，均打开 [101 场](http://127.0.0.1:3100/seat/101)。以下步骤从初始库存 6 开始。每做一步，重新运行下面三条 SQL。

| 操作 | 余票 | 1 排 1 座的占用 | 订单历史 |
|---|---:|---|---|
| A 确认锁座 | 5 | A | A 待支付 |
| B 在旧页面确认同座 | 5 | A | 无新增 |
| A 在订单页取消 | 6 | 无 | A 已取消 |
| B 刷新后重新确认 | 5 | B | B 待支付，保留 A 的历史 |
| B 支付 | 5 | B | B 已支付，A 已取消 |

```sql
SELECT remaining,version FROM screening WHERE id=101;
SELECT account,state,order_no FROM booking WHERE screening_id=101;
SELECT s.row_no,s.col_no,b.account,b.state FROM seat_claim s
JOIN booking b ON s.order_no=b.order_no WHERE s.screening_id=101;
```

**常见卡点**　B 还在旧页面看到灰色座位时，先刷新。此处没有实时推送。若 A 已经付过款，换一笔待支付订单验证。

**练习**　A 的取消请求在 B 重新锁座后又来了一次。指出哪条 SQL 阻止二次加库存，以及为什么 B 的占用不会被释放。

<details>
<summary>做完再看 · 自测提示</summary>

旧订单已经是 CANCELLED，按 `state='PENDING'` 更新会影响 0 行，方法随即抛出异常。就算以后修改代码，按旧订单号删除也匹配不到 B 的新占用。

</details>

---

下一章 · [让两个人同时抢同一座位](14-race.md)
