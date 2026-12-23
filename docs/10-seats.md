# 10 · 从场次生成座位图

[全书目录](README.md) · [上一章](09-login.md) · [下一章](11-book.md)

**本章结果**　从《逐光者》进入 101 场，看到两排三座。点击座位只改变浏览器的选中状态，刷新后恢复。此时还没有向数据库写订单。

## 1. 先分清三种数据

读 [app/seat-selection/page.tsx](../_references/Maoyan-Movie-System/frontend/src/app/seat-selection/page.tsx) 的 `handleSeatClick`，再读 [SeatService.java](../_references/Maoyan-Movie-System/backend/service/src/main/java/com/maoyan/service/SeatService.java) 的 `assembleSeatLayout`。原版从影厅获取布局，区分不可用、已售、自己锁定、他人锁定和空闲。学习版每次只选一座，展示空闲、待支付、已售。**刚点中的座位**只存在当前页面的 React 状态中，**别人已经提交的座位**由服务端判定。

现在就定义下一章需要的两张表，以后查座位时不用换接口。

- `booking` 留下订单历史，价格和座位在下单时保存。取消后仍要能查到这笔订单。
- `seat_claim` 表示当前占用。主键是场次、排、列，取消时删掉占用，支付后保留。一个订单只能占用一个座位，这是学习版主动简化的规则。

**追加** `backend/src/main/resources/schema.sql`

```sql
CREATE TABLE booking (
  order_no VARCHAR(36) PRIMARY KEY,
  account VARCHAR(24) NOT NULL REFERENCES viewer(account),
  screening_id BIGINT NOT NULL REFERENCES screening(id),
  row_no INT NOT NULL CHECK (row_no BETWEEN 1 AND 2),
  col_no INT NOT NULL CHECK (col_no BETWEEN 1 AND 3),
  cost INT NOT NULL CHECK (cost > 0),
  state VARCHAR(12) NOT NULL CHECK (state IN ('PENDING','PAID','CANCELLED')),
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP NOT NULL
);

CREATE TABLE seat_claim (
  screening_id BIGINT NOT NULL REFERENCES screening(id),
  row_no INT NOT NULL CHECK (row_no BETWEEN 1 AND 2),
  col_no INT NOT NULL CHECK (col_no BETWEEN 1 AND 3),
  order_no VARCHAR(36) NOT NULL UNIQUE REFERENCES booking(order_no),
  PRIMARY KEY (screening_id,row_no,col_no)
);
```

## 2. 把稀疏的占用记录变成六个位置

**新建** `backend/src/main/java/lab/ticket/LayoutController.java`

```java
package lab.ticket;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.NOT_FOUND;

@RestController
public class LayoutController {
    private final JdbcTemplate db;
    public LayoutController(JdbcTemplate db) { this.db = db; }
    public record Seat(int row, int col, String state) {}

    @GetMapping("/api/seat/layout")
    public List<Seat> layout(@RequestParam("scheduleId") long id) {
        int count = db.queryForObject("SELECT COUNT(*) FROM screening WHERE id=?",
                                      Integer.class, id);
        if (count == 0) throw new ResponseStatusException(NOT_FOUND);
        Map<String,String> taken = new HashMap<>();
        db.query("""
            SELECT s.row_no,s.col_no,b.state
            FROM seat_claim s JOIN booking b ON b.order_no=s.order_no
            WHERE s.screening_id=?
            """, rs -> {
                String key = rs.getInt(1) + "-" + rs.getInt(2);
                taken.put(key, rs.getString(3));
            }, id);
        var result = new ArrayList<Seat>();
        for (int r = 1; r <= 2; r++) {
            for (int c = 1; c <= 3; c++) {
                result.add(new Seat(r, c, taken.getOrDefault(r + "-" + c, "FREE")));
            }
        }
        return result;
    }
}
```

`JOIN` 用订单号把占用和状态连起来。先查一次所有占用，再在内存里填六个位置，避免逐座执行 SQL。原版 [SeatLockScriptService.java](../_references/Maoyan-Movie-System/backend/service/src/main/java/com/maoyan/service/infrastructure/SeatLockScriptService.java) 在没有 Redis 客户端时，`getSeatOwner` 返回空，座位图有可能把待支付座位显示为空闲。这里直接查 H2 占用表，页面和数据库更容易对照。无论页面怎样显示，提交时都得再检查。

## 3. 选中一座，先不提交

**新建** `frontend/app/seat/[id]/Confirm.tsx`

```tsx
export default function Confirm(p: {scheduleId: number, row: number, col: number}) {
  return <p>已选 {p.row} 排 {p.col} 座，尚未提交</p>
}
```

**新建** `frontend/app/seat/[id]/page.tsx`

```tsx
'use client'
import { useEffect, useState } from 'react'
import { useParams } from 'next/navigation'
import { api } from '../../http'
import Confirm from './Confirm'

type Seat = {row: number, col: number, state: 'FREE' | 'PENDING' | 'PAID'}
const label = {FREE: '可选', PENDING: '已锁', PAID: '已售'}

export default function Seats() {
  const {id} = useParams<{id: string}>()
  const [seats, setSeats] = useState<Seat[]>([])
  const [picked, setPicked] = useState<Seat | null>(null)
  const [error, setError] = useState('')
  useEffect(() => {
    setPicked(null)
    api<Seat[]>('/api/seat/layout?scheduleId=' + encodeURIComponent(id))
      .then(setSeats).catch(e => setError(e.message))
  }, [id])
  if (error) return <p role="alert">{error}</p>
  if (!seats.length) return <p>加载中…</p>
  return <>
    <h1>场次 {id} · 选座</h1>
    <p>银幕方向 ↑</p>
    <div style={{display:'grid', gridTemplateColumns:'repeat(3, 1fr)', gap:8}}>
      {seats.map(s => <button key={s.row + '-' + s.col}
        disabled={s.state !== 'FREE'} aria-pressed={s === picked}
        onClick={() => setPicked(s === picked ? null : s)}>
        {s.row} 排 {s.col} 座 · {s === picked ? '已选' : label[s.state]}
      </button>)}
    </div>
    {picked && <Confirm key={picked.row + '-' + picked.col}
      scheduleId={Number(id)} row={picked.row} col={picked.col} />}
  </>
}
```

`picked` 保存的就是数组里被点中的对象，所以这里可直接比较引用。重新取新数组时要清空选择，或改成比较排和列。

**验证**　重启 A，直接打开 [101 场](http://127.0.0.1:3100/seat/101)。不登录也能查看。点 1 排 1 座，再点同一个按钮取消，观察 Network 中没有提交请求。执行 `SELECT COUNT(*) FROM seat_claim;` 应为 0。访问 `/seat/999` 应提示 404。

**常见卡点**　如果返回 401，检查第 9 章的 `excludePathPatterns` 是否精确放行 `/api/seat/layout`。不要把整个 `/api/seat/**` 都放行。

**练习**　选中后刷新，解释为什么选择丢失。再考虑如果把所有座位都设为可点击，服务端还需要怎样保护已售座位？

<details>
<summary>做完再看 · 自测提示</summary>

刷新会重新创建组件，初始 `picked` 是空。已售座位的占用记录仍在，第 11 章用联合主键拦住重复占用。页面上的禁用按钮只能减少误操作。

</details>

---

下一章 · [锁一个座位，生成一笔订单](11-book.md)
