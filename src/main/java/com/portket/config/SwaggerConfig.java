package com.portket.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.Contact;

@Configuration
@Profile("!prod")
public class SwaggerConfig {

    @Bean
    public OpenAPI customOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("Portket API")
                        .version("1.0")
                        .description("Portket 포트폴리오 리밸런싱 서비스 API")
                        .contact(new Contact().name("Portket Team").email("portket@example.com")));
    }
}