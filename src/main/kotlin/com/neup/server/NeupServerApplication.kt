package com.neup.server

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.scheduling.annotation.EnableScheduling

@SpringBootApplication
@EnableScheduling
class NeupServerApplication

fun main(args: Array<String>) {
    runApplication<NeupServerApplication>(*args)
}
