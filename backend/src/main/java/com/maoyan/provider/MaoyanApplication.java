package com.maoyan.provider;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.mybatis.spring.annotation.MapperScan;

@SpringBootApplication(scanBasePackages = "com.maoyan")
@MapperScan("com.maoyan.dao.mapper")
public class MaoyanApplication {

    public static void main(String[] args) {
        SpringApplication.run(MaoyanApplication.class, args);
    }
}
