package com.upc.computer.config;

import com.upc.computer.common.JwtUtil;
import com.upc.computer.service.AuthService;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.*;

@Configuration
public class CoreBusinessWebConfiguration implements WebMvcConfigurer {
    private final JwtUtil jwt;
    private final AuthService auth;
    public CoreBusinessWebConfiguration(JwtUtil jwt,AuthService auth){this.jwt=jwt;this.auth=auth;}
    @Override public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new CoreBusinessAccessInterceptor(jwt,auth))
                .addPathPatterns("/mes/**","/production/**","/material/**","/quality/**","/warehouse/**");
    }
}
