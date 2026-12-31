package com.portket;

import com.portket.config.GoalRecommendationProperties;
import com.portket.config.PublicQuoteProperties;
import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.servers.Server;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.web.context.WebApplicationContext;

@SpringBootApplication
@EnableConfigurationProperties({GoalRecommendationProperties.class, PublicQuoteProperties.class})
@OpenAPIDefinition(servers = {
        @Server(url = "/", description = "Default Server URL")
})
public class PortketApplication {

    public static void main(String[] args) {
        ConfigurableApplicationContext context = SpringApplication.run(PortketApplication.class, args);

        // 배치 전용 실행 모드는 잡이 끝나면 프로세스가 죽어야 한다. 호출한 쪽(cron·외부
        // 오케스트레이터)이 종료 코드로 성공·실패를 판정하기 때문이다. 웹으로 뜬 경우는
        // 계속 살아 있어야 하므로 컨텍스트 종류로 갈라 판단한다.
        //
        // exit(...) 는 등록된 ExitCodeGenerator 를 평가하므로 잡 실패가 0 이 아닌 코드로
        // 전달된다. 이 처리가 없으면 잡이 실패해도 JVM 이 정상 종료로 끝나 실패를 놓친다.
        if (!(context instanceof WebApplicationContext)) {
            System.exit(SpringApplication.exit(context));
        }
    }

}
