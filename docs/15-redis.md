# 15 · 用 Redis 验证临时锁与过期

[全书目录](README.md) · [上一章](14-race.md) · [下一章](16-events.md)

**本章结果**　实际运行一个 Redis 7 容器，让两个客户端争同一个键。观察过期、重新获得和迟到的释放请求。第 14 章主线仍能独立运行，本章是在命令行隔离验证原理，不会让 Java 程序自动改用 Redis。

## 1. 对照原版的两个阶段

读 [SeatLockScriptService.java](../_references/Maoyan-Movie-System/backend/service/src/main/java/com/maoyan/service/infrastructure/SeatLockScriptService.java) 的 `lockSeats`、`releaseSeats` 和 `getSeatOwner`。原版用 Lua 先检查一组座位，再写带过期时间的锁，释放时核对持有人。[CacheConstants.java](../_references/Maoyan-Movie-System/backend/common/src/main/java/com/maoyan/common/constants/CacheConstants.java) 中座位锁和支付超时都设成 15 分钟。未注入 Redis 客户端时获取锁的分支会放行，交给数据库做最终检查。读 [application.yml](../_references/Maoyan-Movie-System/backend/provider/src/main/resources/application.yml)，区分本地默认配置和额外服务的配置。

本实验把 15 分钟缩成 3 秒，只选一个座位。键里包含场次、排和列。值用每次请求都不同的随机标识。这样同一个用户过期后再申请新锁，之前的释放请求也无法误删新锁。原版脚本用用户编号比较，读源码时要区分两种做法。

## 2. 启动一次性实验环境

需要已启动的 Docker。以下命令在终端 C 的同一个 zsh 会话里执行。容器不映射宿主机端口，命令通过 `docker exec` 进入容器。固定名称若已被占用，先为自己的实验换一个新名称，后续命令同步替换。

```bash
docker run -d --rm --name ticket-lab-redis --network none redis:7-alpine
ticket_redis() { docker exec ticket-lab-redis redis-cli --raw "$@"; }
ticket_redis PING
```

看到 `PONG` 再往下走。下面整段一次执行，避免手动输入时先过期。

```bash
seat_key='ticket:seat:101:1:1'
owner_a=$(uuidgen)
owner_b=$(uuidgen)
ticket_redis SET "$seat_key" "$owner_a" NX EX 3
ticket_redis SET "$seat_key" "$owner_b" NX EX 60
ticket_redis GET "$seat_key"
ticket_redis TTL "$seat_key"
sleep 4
ticket_redis TTL "$seat_key"
ticket_redis SET "$seat_key" "$owner_b" NX EX 60
```

`NX` 只允许键不存在时写入，`EX` 在同一条命令中指定过期秒数。第一条返回 `OK`，第二条在 `--raw` 模式下为空行，读到 A 的标识，TTL 接近 3。四秒后 TTL 为 `-2`，表示键已经不存在。B 重试得到 `OK`。

## 3. 模拟迟到的取消

如果 A 此时直接删除键，会删掉 B 的锁。把验证持有人和删除写在同一段 Lua 中，中间不允许其他命令穿插。以下写法适用于本实验使用的 Redis 7，参阅 [Redis 的锁与安全释放说明](https://redis.io/docs/latest/develop/clients/patterns/distributed-locks/)。

```bash
release_script='if redis.call("GET",KEYS[1]) == ARGV[1] then
  return redis.call("DEL",KEYS[1])
end
return 0'
ticket_redis EVAL "$release_script" 1 "$seat_key" "$owner_a"
ticket_redis GET "$seat_key"
ticket_redis EVAL "$release_script" 1 "$seat_key" "$owner_b"
ticket_redis EXISTS "$seat_key"
```

`1` 告诉脚本后面有一个键，其余是参数。应依次看到 0、B 的标识、1、0。若 B 在你阅读时也过期，先重做 B 的 `SET`，再整段执行。

## 4. 把现象放回购票系统

| 观察 | 能得出的结论 | 还要查什么 |
|---|---|---|
| B 的 NX 写入失败 | 这一刻键已被占用 | 对应订单是否已经提交 |
| Redis 键过期 | 临时锁已消失 | 数据库里是否还有待支付订单和占用 |
| 支付事务成功 | 学习库已扣分且保留占用 | 其他页面的缓存是否更新 |

Redis 键的到期不会执行第 13 章的 SQL。原版还有 [OrderService.java](../_references/Maoyan-Movie-System/backend/service/src/main/java/com/maoyan/service/OrderService.java) 的过期扫描。把“获得临时锁”“写入订单”“到期关单”分开验证，就能解释为什么单看座位图不足以证明买票成功。

**常见卡点**　新开终端后 `ticket_redis` 函数会丢失，重输函数定义即可。`Cannot connect to the Docker daemon` 表示先要启动 Docker。

**练习**　B 持有 101 场的锁时，向 `ticket:seat:102:1:1` 写入另一把锁，预期成功。说明场次编号为什么必须是键的一部分。实验结束后只停止自己创建的容器。

```bash
docker stop ticket-lab-redis
```

<details>
<summary>做完再看 · 自测提示</summary>

在 B 的锁还有效时运行 `ticket_redis SET ticket:seat:102:1:1 "$owner_a" NX EX 60`。场次不同，两个键互不影响。只用排和列会让不同时段的同一物理座位互相阻塞。

</details>

---

下一章 · [用发件箱把订单事件交给 RocketMQ](16-events.md)
