package edu.virginia.arms.config;

import edu.virginia.arms.entity.enums.UserRole;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.format.FormatterRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Registers formatters/converter for Spring MVC data binding.
 */
@Configuration
public class WebMvcConfig implements WebMvcConfigurer {

    @Override
    public void addFormatters(FormatterRegistry registry) {
        registry.addConverter(new Converter<String, UserRole>() {
            @Override
            public UserRole convert(String source) {
                return UserRole.valueOf(source.toUpperCase());
            }
        });
    }
}
