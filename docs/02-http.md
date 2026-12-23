# 02 · 让浏览器调用一个 Java 方法

[全书目录](README.md) · [上一章](01-map.md) · [下一章](03-h2.md)

**本章结果**　在浏览器访问 `/ping`，让断点停在自己写的 Java 方法上，看到 Java 对象变成 JSON。只需要第 1 章检查过的 JDK 和 Maven。

## 谁来调用方法

看 [MaoyanApplication.java](../_references/Maoyan-Movie-System/backend/provider/src/main/java/com/maoyan/provider/MaoyanApplication.java) 的 `main`，再看 [MovieController.java](../_references/Maoyan-Movie-System/backend/provider/src/main/java/com/maoyan/provider/controller/MovieController.java) 的 `getHotMovies`。启动时 Spring 扫描被标记的类，把请求路径和方法登记起来。收到匹配的请求后，Spring 调用方法，并把返回对象交给 JSON 转换器。学习版把所有 Java 文件放在 `lab.ticket` 包里，启动类就能扫描到同包的控制器。

## 1. 准备 Maven 工程

在终端 C 执行。每个标为“新建”的代码块都要亲手写到紧挨着的路径。文件不存在就先在编辑器里创建父目录。

```bash
mkdir -p backend/src/main/java/lab/ticket backend/src/main/resources
```

在编辑器中把 `backend/pom.xml` 识别为 Maven 项目。如果你会用 Git 保存进度，建议在根目录现有的 `.gitignore` 末尾加上 `/backend/target/`、`/frontend/node_modules/` 和 `/frontend/.next/`，各占一行，保留原有规则。

下面的文件一次列好主线依赖。Web 提供服务器和 JSON，MyBatis-Plus 携带 JDBC 相关依赖，H2 是数据库。第 8、9 章才用密码编码和 JWT。`runtime` 表示这些实现运行时需要，编写业务代码时面向 API。

**新建** `backend/pom.xml`

```xml
<project xmlns="http://maven.apache.org/POM/4.0.0">
  <modelVersion>4.0.0</modelVersion>
  <parent>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-parent</artifactId>
    <version>3.2.3</version>
    <relativePath/>
  </parent>
  <groupId>lab</groupId>
  <artifactId>ticket</artifactId>
  <version>1.0.0</version>
  <properties>
    <java.version>21</java.version>
    <jjwt.version>0.12.5</jjwt.version>
  </properties>
  <dependencies>
    <dependency>
      <groupId>org.springframework.boot</groupId>
      <artifactId>spring-boot-starter-web</artifactId>
    </dependency>
    <dependency>
      <groupId>com.baomidou</groupId>
      <artifactId>mybatis-plus-spring-boot3-starter</artifactId>
      <version>3.5.5</version>
    </dependency>
    <dependency>
      <groupId>com.h2database</groupId>
      <artifactId>h2</artifactId>
      <scope>runtime</scope>
    </dependency>
    <dependency>
      <groupId>org.springframework.security</groupId>
      <artifactId>spring-security-crypto</artifactId>
    </dependency>
    <dependency>
      <groupId>io.jsonwebtoken</groupId>
      <artifactId>jjwt-api</artifactId>
      <version>${jjwt.version}</version>
    </dependency>
    <dependency>
      <groupId>io.jsonwebtoken</groupId>
      <artifactId>jjwt-impl</artifactId>
      <version>${jjwt.version}</version>
      <scope>runtime</scope>
    </dependency>
    <dependency>
      <groupId>io.jsonwebtoken</groupId>
      <artifactId>jjwt-jackson</artifactId>
      <version>${jjwt.version}</version>
      <scope>runtime</scope>
    </dependency>
  </dependencies>
  <build>
    <plugins>
      <plugin>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-maven-plugin</artifactId>
      </plugin>
    </plugins>
  </build>
</project>
```

**新建** `backend/src/main/resources/application.properties`

```properties
server.address=127.0.0.1
server.port=8091
spring.datasource.url=jdbc:h2:mem:tickets;DB_CLOSE_DELAY=-1
spring.datasource.username=sa
spring.datasource.password=
spring.sql.init.mode=always
spring.h2.console.enabled=true
spring.h2.console.path=/h2-console
```

学习版用 8091 避开原版 8080。空密码和 H2 控制台只用于本机的临时数据。不要对外开放端口。

## 2. 写入口和第一个控制器

**新建** `backend/src/main/java/lab/ticket/TicketApp.java`

```java
package lab.ticket;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class TicketApp {
    public static void main(String[] args) {
        SpringApplication.run(TicketApp.class, args);
    }
}
```

**新建** `backend/src/main/java/lab/ticket/PingController.java`

```java
package lab.ticket;

import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class PingController {
    @GetMapping("/ping")
    public Map<String, String> ping() {
        return Map.of("message", "影院开门了");
    }
}
```

`@RestController` 让返回值写入 HTTP 响应体。`Map.of` 创建一对键值，浏览器看到的是 JSON。保留这个接口，后续排错可以随时用它确认服务是否还活着。

## 3. 启动并命中断点

终端 A 在根目录启动。看到 `Started TicketApp` 后保持窗口打开。

```bash
mvn -f backend/pom.xml spring-boot:run
```

终端 C 发请求，`-i` 让响应头也显示出来。

```bash
curl -i http://127.0.0.1:8091/ping
```

预期状态为 200，正文为 `{"message":"影院开门了"}`。再请求 `/pingg`，比较 404。要看调用栈，在 A 按 Ctrl+C 停止，以 Maven 工程打开 `backend/pom.xml`，在 `return Map.of` 行点断点，用 IDE 的 Debug 启动 `TicketApp.main`，刷新浏览器。暂停时浏览器会等响应，点 Resume 才能继续。

**常见卡点**　出现 `Port 8091 was already in use` 时检查是否同时用 IDE 和 Maven 启动。只保留自己的一个实例。启动早期提示还没发现 Mapper，下一章会添加。

**练习**　再写一个 `GET /version` 返回 `{"chapter":"02"}`。如果两个不同方法映射到完全相同的 GET 路径，启动时会怎样？

<details>
<summary>做完再看 · 自测提示</summary>

方法名可以自取。给新方法标 `@GetMapping("/version")`，返回 `Map.of("chapter", "02")`。两个处理方法的请求条件完全相同时，Spring 启动时会报映射歧义，通常能搜到 `Ambiguous mapping`。

</details>

---

下一章 · [把 25 部热映电影放进 H2](03-h2.md)
