package com.portket.config;

import com.portket.app.constant.NavRange;
import org.springframework.core.convert.converter.Converter;
import org.springframework.format.FormatterRegistry;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebMvcConfig implements WebMvcConfigurer {

    @Override
    public void addFormatters(FormatterRegistry registry) {
        registry.addConverter(new NavRangeConverter());
    }

    static class NavRangeConverter implements Converter<String, NavRange> {
        @Override
        public NavRange convert(String source) {
            return NavRange.fromCode(source)
                    .orElseThrow(() -> new IllegalArgumentException(
                            "Invalid range: " + source + " (allowed: 3M, 6M, 1Y, 2Y, ALL)"));
        }
    }
}
