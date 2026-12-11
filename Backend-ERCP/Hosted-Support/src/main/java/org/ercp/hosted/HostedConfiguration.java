package org.ercp.hosted;

import feign.RequestInterceptor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Profile;
import org.springframework.core.Ordered;

import java.time.Duration;

@AutoConfiguration
@Profile("hosted")
public class HostedConfiguration {
    @Bean
    HostedActivityWindow hostedActivityWindow() {
        return new HostedActivityWindow(Duration.ofMinutes(10));
    }

    @Bean
    RequestInterceptor serviceAuthentication(@Value("${ERCP_INTERNAL_TOKEN}") String token,
            @Value("${ercp.hosted.gateway:false}") boolean gateway) {
        if (token.length() < 32) throw new IllegalArgumentException("ERCP_INTERNAL_TOKEN must contain at least 32 characters");
        return request -> {
            request.removeHeader(ServiceTokenFilter.HEADER);
            request.header(ServiceTokenFilter.HEADER, token);
            request.removeHeader(ServiceTokenFilter.INTERACTIVE_HEADER);
            if (gateway) request.header(ServiceTokenFilter.INTERACTIVE_HEADER, "true");
        };
    }

    @Bean
    @ConditionalOnProperty(name = "ercp.hosted.gateway", havingValue = "false", matchIfMissing = true)
    FilterRegistrationBean<ServiceTokenFilter> serviceBoundary(
            @Value("${ERCP_INTERNAL_TOKEN}") String token, HostedActivityWindow activity) {
        var registration = new FilterRegistrationBean<>(new ServiceTokenFilter(token, activity));
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }
}
