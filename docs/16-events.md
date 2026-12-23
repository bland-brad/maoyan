# 16 · 用发件箱把订单事件交给 RocketMQ

[全书目录](README.md) · [上一章](15-redis.md) · 终章

**本章结果**　支付提交时，在同一个数据库事务内留下一条“订单已支付”事件。先观察没有消息服务时的行为，再把这条事件手动发到一个隔离的 RocketMQ 实例，消费后核对订单号。最后模拟一次发送失败。

## 1. 为什么不能只在支付方法里发消息

假设先改积分再发消息。消息到了，数据库却回滚，下游可能给未付款的人出票。反过来，数据库提交后进程刚好退出，消息又有可能根本没发。**发件箱（Outbox）** 把“需要通知下游”本身存为一行数据，和支付一起提交。另一个步骤负责送信。

沿 [PaymentService.java](../_references/Maoyan-Movie-System/backend/service/src/main/java/com/maoyan/service/PaymentService.java) 的 `outboxService.writeEvent` 读 [OutboxService.java](../_references/Maoyan-Movie-System/backend/service/src/main/java/com/maoyan/service/infrastructure/OutboxService.java) 的 `pollAndSend`、[OutboxEventMapper.java](../_references/Maoyan-Movie-System/backend/dao/src/main/java/com/maoyan/dao/mapper/OutboxEventMapper.java) 和 [OrderEventConsumer.java](../_references/Maoyan-Movie-System/backend/service/src/main/java/com/maoyan/service/mq/OrderEventConsumer.java) 的 `onMessage`。原版的实际主题名在 [MQConstants.java](../_references/Maoyan-Movie-System/backend/common/src/main/java/com/maoyan/common/constants/MQConstants.java)。阅读时，分别找出下面三步由哪个方法完成。

- **写事件。** 原版将对象序列化为 JSON，写入 `outbox_event`。注意 `writeEvent` 捕获序列化异常后记录日志，不能仅凭“在事务内调用”就断言所有故障都会回滚。
- **投递。** 没有 `RocketMQTemplate` 时轮询直接返回。提供模板后，轮询每次查询最多 100 个 `PENDING` 事件，同步发送并更新状态。
- **消费。** 原版按事件类型处理，例如支付后重建已售座位数据。消息到达消费者之前，业务库已经决定这张票是否支付成功。

## 2. 在主线工程里加入最小发件箱

本书只记录 `ORDER_PAID`，一张订单最多成功支付一次，因此选订单号作为这类事件的唯一键。将来加入其他事件，可以使用独立事件 ID 和业务唯一约束。下面的 `delivery` 描述送信情况，和 `booking.state` 的付款情况分开。

**追加** `backend/src/main/resources/schema.sql`

```sql
CREATE TABLE ticket_event (
  order_no VARCHAR(36) PRIMARY KEY REFERENCES booking(order_no),
  event_type VARCHAR(30) NOT NULL,
  delivery VARCHAR(10) NOT NULL DEFAULT 'PENDING'
    CHECK (delivery IN ('PENDING','SENT','FAILED')),
  retries INT NOT NULL DEFAULT 0
);
```

**插入** `backend/src/main/java/lab/ticket/PaymentService.java`

在第 12 章 `pay` 方法中，找到 `if (debited != 1) throw ...` 这一整行，紧接着写下方语句，保留方法末尾的右花括号。这里不捕获插入失败，异常应该中断整个支付事务。

```java
        db.update("""
            INSERT INTO ticket_event(order_no,event_type)
            VALUES(?,'ORDER_PAID')
            """, no);
```

重启 A，在 C 运行 `node frontend/race.mjs`。暂时**不要启动消息队列**。在 H2 中执行下面的联表查询。

```sql
SELECT b.order_no,b.state,e.event_type,e.delivery,e.retries
FROM booking b LEFT JOIN ticket_event e ON b.order_no=e.order_no
ORDER BY b.created_at;
```

预期已取消那行没有事件，已支付那行只有一条 `ORDER_PAID / PENDING / 0`。这证明支付成功并且产生了待发送记录。此时还没有任何消息到达 Broker。内存库重启会清空发件箱，本实验期间保持 A 运行。实际需要跨进程重启恢复消息时必须用持久化存储。

## 3. 单独启动 RocketMQ

需要已启动的 Docker。下面把 NameServer（保存路由信息）和 Broker（接收并保存消息）放进同一个实验容器，用内部网络隔离，不向宿主机映射端口。管理命令也在容器里运行。这样可以只观察消息的来去，Java 主线不依赖 MQ 客户端。原项目的 Spring 定时发送由你在下面手动完成。

在终端 C 依次执行。若固定名称已存在，先换一组未使用的名称。首次拉取镜像可能要等一会儿。镜像及命令入口可对照 [RocketMQ 官方 Docker 快速入门](https://rocketmq.apache.org/docs/quickStart/02quickstartWithDocker/)。

```bash
docker pull apache/rocketmq:5.3.2
docker network create --internal ticket-mq-net
docker run -d --name ticket-lab-mq --network ticket-mq-net \
  -e JAVA_OPT_EXT='-Xms256m -Xmx256m -Xmn96m -XX:MaxDirectMemorySize=256m' \
  apache/rocketmq:5.3.2 sh -c 'echo brokerIP1=127.0.0.1 > /tmp/lab.conf; sh mqnamesrv & exec sh mqbroker -n 127.0.0.1:9876 -c /tmp/lab.conf'
docker logs ticket-lab-mq 2>&1 | grep 'boot success'
```

过几秒重复最后一行，等到 Name Server 和 broker 两条成功日志再继续。下面定义的是当前终端里的函数，换终端需要重新定义。

```bash
ticket_mq() { docker exec ticket-lab-mq sh mqadmin "$@"; }
ticket_mq updateTopic -n 127.0.0.1:9876 -b 127.0.0.1:10911 -t TicketLab -r 1 -w 1
```

这会建一个读写队列数都是 1 的实验主题 `TicketLab`。原版用的主题是 `maoyan_order_event`，与练习分开。

## 4. 发送数据库里的那一条事件

运行第一行，粘贴第 14 章脚本最后打印的已支付订单号，按回车。然后运行下面的命令。`-k` 是消息键，`-c` 是标签，`-p` 是消息正文。

```bash
read -r paid_no
event_body=$(printf '{"type":"ORDER_PAID","orderNo":"%s"}' "$paid_no")
ticket_mq sendMessage -n 127.0.0.1:9876 -t TicketLab -k "$paid_no" -c ORDER_PAID -p "$event_body"
ticket_mq consumeMessage -n 127.0.0.1:9876 -t TicketLab -c 1
```

在一个新建的空主题中，发送结果应有 `SEND_OK`，消费输出里能找到 `BODY:` 和相同的订单号。若重复运行，命令可能先读到旧消息，需核对正文。`SEND_OK` 说明发送方拿到了成功回执，不能单独证明下游业务已经执行。

只在收到发送成功回执后，在以下 SQL 中将 `粘贴已支付订单号` 替换成刚才的编号，保留单引号。原项目也是在发送返回后标记已发送。

```sql
UPDATE ticket_event SET delivery='SENT'
WHERE order_no='粘贴已支付订单号' AND delivery='PENDING';
SELECT * FROM ticket_event;
```

预期影响 1 行，再执行相同的 UPDATE 影响 0 行。到这里你已亲手走过“取待发送事件、发送、记回执”三个步骤。练习版没有后台自动发信，这让你能在每一步停下来查数据。

## 5. 复现失败记录为什么没有再次出现

保持第一笔事件为 `SENT`。在浏览器登录刚才脚本创建的任一账号，选 102 场一个空座并支付。现在只有第二条记录处于 `PENDING`。先查看整表，再在 H2 中模拟发送程序捕获异常后的写入。

```sql
SELECT * FROM ticket_event;
UPDATE ticket_event SET delivery='FAILED', retries=retries+1
WHERE delivery='PENDING';
SELECT * FROM ticket_event WHERE delivery='PENDING';
SELECT * FROM ticket_event WHERE delivery='FAILED';
```

第三句查到 0 行，第四句有 1 行。对照原版 `markFailed` 和 `selectPending`，前者改成 `FAILED`，后者只选 `PENDING`。单靠这段轮询，失败行不会再次被选中。这里模拟的是状态变化，未在原项目制造真实宕机。

**改进练习**　确认这次模拟没有发送第二条消息后，把它恢复为可选状态。真实超时可能发生在 Broker 已收到消息之后，要先核对投递记录并确保重复消费安全。

```sql
UPDATE ticket_event SET delivery='PENDING'
WHERE delivery='FAILED' AND retries<3;
SELECT * FROM ticket_event WHERE delivery='PENDING';
```

现在能重新查到这一行。若发送已成功而进程来不及标记 `SENT`，下次还可能再发。下游可以用唯一事件编号做去重，把“登记已处理”和“写入出票记录”放在同一事务中。相同消息处理两次，业务结果只改变一次，这就叫幂等。

## 6. 排错、清理与结业自测

如果 `mqadmin` 找不到路由，先看两条启动日志和建主题结果。不要把第 15 章的 `--network none` 沿用到这里，Broker 启动时需要可用的网络接口。本章使用单容器内部地址，宿主机的 Java 服务无法直接访问这个回环地址。

只清理本章自己创建的实验容器和网络。`-v` 会一起清理该容器的匿名卷，练习消息不保留。

```bash
docker rm -fv ticket-lab-mq
docker network rm ticket-mq-net
```

合上教程，用自己的话回答下面三个问题。

1. 一张电影卡片从哪条记录来？为什么第 9 部有详情却看不到？
2. 两个人看到空座，为什么只有一笔有效订单？哪个条件负责防重，哪个机制负责撤回库存？
3. 如果下游没收到支付通知，要先查订单、发件箱还是队列？请分别说明 `PENDING`、`FAILED`、`SENT` 时要检查什么。

能用一次真实请求、一组 SQL 查询和一条消息回执解释这三件事，就完成了这套练习。

<details>
<summary>做完再看 · 自测提示</summary>

先看订单状态。只有业务确认支付后才检查发件箱。PENDING 先看发送器是否运行，FAILED 看失败原因和重试安排，SENT 则用订单号对照消息与消费端的处理记录。相同订单出现两次投递时，检查下游是否只执行了一次。

</details>

---

回到 [全书目录](README.md)
