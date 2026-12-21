package com.neup.server

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication

@SpringBootApplication
class NeupServerApplication

fun main(args: Array<String>) {
    runApplication<NeupServerApplication>(*args)
}
