package com.lensen.one.server

import org.mybatis.spring.annotation.MapperScan
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.context.properties.ConfigurationPropertiesScan
import org.springframework.boot.runApplication
import org.springframework.scheduling.annotation.EnableScheduling

@SpringBootApplication
@EnableScheduling
@ConfigurationPropertiesScan
@MapperScan("com.lensen.one.server.mapper")
class OneServerApplication

fun main(args: Array<String>) {
    runApplication<OneServerApplication>(*args)
}
