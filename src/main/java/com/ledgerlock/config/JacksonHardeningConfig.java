package com.ledgerlock.config;

import com.fasterxml.jackson.core.StreamReadConstraints;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class JacksonHardeningConfig {

    public static final int MAX_JSON_NESTING_DEPTH = 32;
    public static final int MAX_JSON_STRING_LENGTH = 16_384;

    @Bean
    public Jackson2ObjectMapperBuilderCustomizer jacksonHardeningCustomizer() {
        return builder -> builder.postConfigurer(objectMapper ->
                objectMapper.getFactory().setStreamReadConstraints(
                        StreamReadConstraints.builder()
                                .maxNestingDepth(MAX_JSON_NESTING_DEPTH)
                                .maxStringLength(MAX_JSON_STRING_LENGTH)
                                .build()
                )
        );
    }
}
