# 07 · 按日期选影院和场次

[全书目录](README.md) · [上一章](06-detail.md) · [下一章](08-register.md)

**本章结果**　从电影详情选日期，再选具体影院和时间，交给选座页的是唯一的场次编号。一场电影可以在不同影院同时播放，只传 `movieId` 会把不同影厅的座位混在一起。

## 1. 在电影和座位间补上场次

读 [ScheduleController.java](../_references/Maoyan-Movie-System/backend/provider/src/main/java/com/maoyan/provider/controller/ScheduleController.java) 的 `getAvailableDates` 和 `getSchedulesByCinema`，再读 [ScheduleService.java](../_references/Maoyan-Movie-System/backend/service/src/main/java/com/maoyan/service/ScheduleService.java)。原版先查未来七天哪些日期有排片，再按日期取场次并用影院编号分组。学习版数据很少，一次查出该电影所有练习场次，页面按日期过滤。影院名直接存在场次里，每场固定两排、每排三座。价格单位为整数积分。

在第 3 章已有的两个 SQL 文件**末尾追加**。保留原来的电影表和数据。

**追加** `backend/src/main/resources/schema.sql`

```sql
CREATE TABLE screening (
  id BIGINT PRIMARY KEY,
  movie_id BIGINT NOT NULL REFERENCES movie(id),
  cinema VARCHAR(80) NOT NULL,
  show_day DATE NOT NULL,
  start_at VARCHAR(5) NOT NULL,
  price INT NOT NULL CHECK (price > 0),
  remaining INT NOT NULL DEFAULT 6 CHECK (remaining BETWEEN 0 AND 6),
  version INT NOT NULL DEFAULT 0
);
```

**追加** `backend/src/main/resources/data.sql`

```sql
INSERT INTO screening(id,movie_id,cinema,show_day,start_at,price) VALUES
 (101,1,'河畔影院',CURRENT_DATE + 1,'13:30',40),
 (102,1,'城南影院',CURRENT_DATE + 1,'19:00',45),
 (103,1,'河畔影院',CURRENT_DATE + 2,'15:00',35),
 (104,2,'城南影院',CURRENT_DATE + 1,'20:00',50);
```

场次 101 的 1 排 1 座和 102 的 1 排 1 座彼此独立。`remaining` 是还可预订的座位数，`version` 用于检测别人是否已经改过库存。

## 2. 读出按时间排好的场次

**新建** `backend/src/main/java/lab/ticket/ShowController.java`

```java
package lab.ticket;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

@RestController
public class ShowController {
    private final JdbcTemplate db;
    public ShowController(JdbcTemplate db) { this.db = db; }

    public record Show(long id, String cinema, String day, String time,
                       int price, int remaining) {}

    @GetMapping("/ajax/shows")
    public List<Show> shows(@RequestParam("movieId") long movieId) {
        return db.query("""
            SELECT id,cinema,show_day,start_at,price,remaining
            FROM screening WHERE movie_id=? AND show_day>=CURRENT_DATE
            ORDER BY show_day,start_at,id
            """, (rs, i) -> new Show(rs.getLong("id"), rs.getString("cinema"),
                rs.getDate("show_day").toLocalDate().toString(),
                rs.getString("start_at"), rs.getInt("price"), rs.getInt("remaining")),
            movieId);
    }
}
```

这里引入 Spring 的 `JdbcTemplate`，它与前面的 Mapper 共用数据源。`?` 由参数绑定，`(rs,i)` 每次处理一行，`query` 把这些行收成列表。后面用显式 SQL 做条件更新，便于观察影响行数。正式排片还要考虑当天已经开场、停售等规则，这组练习排片都在明天和后天。

重启 A，在 C 执行 `curl 'http://127.0.0.1:8091/ajax/shows?movieId=1'`，应得到 101、102、103。换成 9 应为 `[]`，空排片是合法结果。

## 3. 把日期和场次接到详情页

**替换** `frontend/app/movie/[id]/Shows.tsx`

```tsx
'use client'
import { useEffect, useState } from 'react'
import { api } from '../../http'

type Show = {id: number, cinema: string, day: string, time: string,
             price: number, remaining: number}

export default function Shows({movieId}: {movieId: number}) {
  const [shows, setShows] = useState<Show[] | null>(null)
  const [day, setDay] = useState('')
  const [error, setError] = useState('')
  useEffect(() => {
    api<Show[]>('/ajax/shows?movieId=' + movieId)
      .then(rows => { setShows(rows); setDay(rows[0]?.day ?? '') })
      .catch(e => setError(e.message))
  }, [movieId])
  if (error) return <p role="alert">{error}</p>
  if (!shows) return <p>加载场次中…</p>
  if (!shows.length) return <p>暂无排片</p>
  const days = Array.from(new Set(shows.map(s => s.day)))
  return <section>
    <h2>选场次</h2>
    <label>日期 <select value={day} onChange={e => setDay(e.target.value)}>
      {days.map(d => <option key={d}>{d}</option>)}
    </select></label>
    {shows.filter(s => s.day === day).map(s => <article key={s.id}>
      {s.cinema} · {s.time} · {s.price} 积分 · 余 {s.remaining} 座{' '}
      <a href={'/seat/' + s.id}>选座</a>
    </article>)}
  </section>
}
```

**验证与排错**　《逐光者》默认显示两家影院，切到第二天只剩河畔影院 15:00。鼠标指向链接，地址应以 `/seat/103` 结尾。第 10 章才创建目标页。若始终只有“暂无排片”，检查是否把 `movie_id` 与 `screening.id` 混用，或新增 SQL 后没有重启。

**练习**　给《最后的守护》加一条新场次，打开 `/movie/9`。能否只改 `data.sql` 就看到它？完成后恢复练习数据。

<details>
<summary>做完再看 · 自测提示</summary>

在 `data.sql` 最后追加 `INSERT INTO screening(id,movie_id,cinema,show_day,start_at,price) VALUES(105,9,'城南影院',CURRENT_DATE + 1,'18:00',30);`。重启 A 后打开第 9 部详情页，查询条件 `movie_id=9` 会读到这条记录。

</details>

---

下一章 · [注册两个观众账号](08-register.md)
