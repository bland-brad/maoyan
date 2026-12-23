# 14 · 让两个人同时抢同一座位

[全书目录](README.md) · [上一章](13-cancel.md) · [下一章](15-redis.md)

**本章结果**　用两个账号尽量同时发起抢座请求，让脚本验证两次请求中只有一次成功。再检查他人操作、重复取消、二次支付和数据库最终记录。需要第 13 章的后端和 Node，无需启动前端或 Redis。

## 1. 为什么还需要一次并发实验

上一章让 B 故意拿着旧页面稍后提交。它能检验“看起来可选的座位仍会冲突”，不能说明两次请求重叠时发生了什么。下面并排发出两次请求，通过 `Promise.all` 等待结果。它不会强制两个服务端线程在同一条 SQL 前相遇。

读 [ScheduleMapper.java](../_references/Maoyan-Movie-System/backend/dao/src/main/java/com/maoyan/dao/mapper/ScheduleMapper.java) 的 `deductStock`，再看 [schema.sql](../_references/Maoyan-Movie-System/backend/provider/src/main/resources/schema.sql) 的 `idx_seat_lock_unique` 和 `idx_order_seat_unique`。可以有两种交错。

| 时刻 | A、B 都读到旧版本 | B 晚一点读 |
|---|---|---|
| 1 | A、B 都读到版本 0 | A 读到版本 0 |
| 2 | A 扣库存，写订单和占用，提交 | A 完成同样操作并提交 |
| 3 | B 按版本 0 更新，影响 0 行 | B 读到版本 1，扣库存成功 |
| 4 | B 没拿到库存，不能建单 | B 插入同座占用失败，事务撤回扣减和新订单 |

因此检查最终事实比盯着一种异常文案可靠。事务使一次下单的写入一起提交或撤回。唯一约束把同场同座的多份占用排除在外。版本检查防止根据过时的库存快照修改整场余票。

## 2. 准备全新的实验

重启 A，确认启动日志后**不要先用网页下单**。脚本自己注册甲乙两个账号，默认在 101 场 1 排 1 座实验。只在本机学习库运行。文件放在你自己写的前端目录下，不放进 `app`，不需要安装测试框架。

**新建** `frontend/race.mjs`

```js
import assert from 'node:assert/strict'

const base = 'http://127.0.0.1:8091'
async function call(path, token, body) {
  const headers = {}
  if (token) headers.Authorization = 'Bearer ' + token
  if (body !== undefined) headers['Content-Type'] = 'application/json'
  const res = await fetch(base + path, {
    method: body === undefined ? 'GET' : 'POST',
    headers, body: JSON.stringify(body)
  })
  const text = await res.text()
  return {status: res.status, data: text ? JSON.parse(text) : null}
}

async function login(account) {
  const form = {account, password: 'TicketLab42!'}
  assert.equal((await call('/api/register', null, form)).status, 201, '请先重启 H2')
  const result = await call('/api/login', null, form)
  assert.equal(result.status, 200)
  return result.data.token
}

const tokens = await Promise.all([login('reader_a'), login('reader_b')])
const seat = {scheduleId: 101, row: 1, col: 1}
const lock = t => call('/api/seat/lock', t, seat)
const pay = (t, orderNo) => call('/api/payment/pay', t, {orderNo})
const cancel = (t, no) => call('/api/order/cancel/' + no, t, {})
const list = async t => (await call('/api/order/list', t)).data
const points = async t => (await call('/api/me', t)).data.points
async function snapshot(left, state) {
  const shows = (await call('/ajax/shows?movieId=1')).data
  const seats = (await call('/api/seat/layout?scheduleId=101')).data
  assert.equal(shows.find(s => s.id === 101).remaining, left)
  assert.equal(seats.find(s => s.row === 1 && s.col === 1).state, state)
  console.log('余票', left, '座位', state)
}

await snapshot(6, 'FREE')
assert.equal((await lock(null)).status, 401)
const attempts = await Promise.all(tokens.map(t => lock(t)))
const codes = attempts.map(x => x.status)
console.log('A、B 的结果', codes)
assert.deepEqual([...codes].sort(), [200, 409])
const i = codes.indexOf(200)
const first = tokens[i]
const other = tokens[1 - i]
const no = attempts[i].data.orderNo
assert.equal((await list(first)).length, 1)
assert.equal((await list(other)).length, 0)
await snapshot(5, 'PENDING')

// 另一账号即使知道订单号也不能操作它。
assert.equal((await cancel(other, no)).status, 409)
assert.equal((await pay(other, no)).status, 409)
// 此时再提交会碰到已存在的占用，检查扣库存和建单都回滚。
assert.equal((await lock(other)).status, 409)
assert.equal((await list(other)).length, 0)
await snapshot(5, 'PENDING')
assert.equal((await cancel(first, no)).status, 200)
assert.equal((await cancel(first, no)).status, 409)
await snapshot(6, 'FREE')

const retry = await lock(other)
assert.equal(retry.status, 200)
const paidNo = retry.data.orderNo
const payments = await Promise.all([pay(other, paidNo), pay(other, paidNo)])
assert.deepEqual(payments.map(x => x.status).sort(), [200, 409])
assert.equal((await cancel(other, paidNo)).status, 409)
assert.equal(await points(first), 500)
assert.equal(await points(other), 460)
assert.deepEqual((await list(first)).map(o => o.state), ['CANCELLED'])
assert.deepEqual((await list(other)).map(o => o.state), ['PAID'])
await snapshot(5, 'PAID')
console.log('全部通过，已支付订单号', paidNo)
```

## 3. 运行并看数据库

在 C 执行 `node frontend/race.mjs`。预期两种可能顺序是 `[200, 409]` 或 `[409, 200]`。脚本结束时打印“全部通过”和已支付订单号。脚本用 `assert` 将预期变成可执行检查，一旦条件不符就停在具体行。

打开 H2 控制台，用下面的查询交叉验证。首次成功扣一张，取消加一张，再次成功扣一张，版本共增加 3。支付没有再次扣库存。

```sql
SELECT remaining,version FROM screening WHERE id=101;
SELECT state,COUNT(*) FROM booking GROUP BY state;
SELECT COUNT(*) FROM seat_claim
 WHERE screening_id=101 AND row_no=1 AND col_no=1;
SELECT account,points FROM viewer ORDER BY account;
```

预期为 `5 / 3`、一笔已取消和一笔已支付、占用行数为 1、两人积分合计 960。不能根据账号名预言谁最后支付。

**常见卡点**　再次运行报注册 409 时，先停后端再启动。只刷新浏览器不会清库。如果收到 500，先查服务日志中的 SQL 异常，不能把任意失败都统计成防重成功。

**练习**　把两次并发锁座改成同场不同座，单独跑到输出 `codes` 即停。两次都成功和有一次版本冲突都可能发生。怎样判断是整场版本竞争，还是同座唯一约束冲突？可以观察第 11 章 `changed` 的值和捕获异常的位置。

<details>
<summary>做完再看 · 自测提示</summary>

可把发请求的那行换成 `const attempts = await Promise.all(tokens.map((t,i) => call('/api/seat/lock', t, {...seat, col: i+1})))`，在输出 codes 后暂时加 `process.exit(0)`。如果冲突来自版本，库存 UPDATE 影响 0 行。若 `changed=1` 之后才捕获重复键异常，再查两条请求的场次和坐标。

</details>

---

下一章 · [用 Redis 验证临时锁与过期](15-redis.md)
