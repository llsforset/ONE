package com.lensen.one.server.config

import com.fasterxml.jackson.datatype.jsr310.deser.LocalDateTimeDeserializer
import com.fasterxml.jackson.datatype.jsr310.ser.LocalDateTimeSerializer
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.format.DateTimeFormatter

@Configuration
class JacksonConfig {

    /** 统一时间格式：yyyy-MM-dd HH:mm:ss（Asia/Shanghai 在 yml 中配置） */
    @Bean
    fun jacksonCustomizer(): Jackson2ObjectMapperBuilderCustomizer =
        Jackson2ObjectMapperBuilderCustomizer { builder ->
            val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
            builder.serializers(LocalDateTimeSerializer(fmt))
            builder.deserializers(LocalDateTimeDeserializer(fmt))
        }
}
