package com.chakchak.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.resource.ResourceUrlProvider;

/**
 * 내용의 해시가 붙은 정적 파일 주소만 브라우저가 오래 보관하게 한다. 내용이 바뀌면 주소가 바뀐다.
 * 그 밖의 응답(화면, 사용자의 이미지, 해시 없는 정적 파일, 없는 파일)에는 손대지 않아
 * Spring Security의 기본값(no-store)이 붙는다. Security는 Cache-Control이 이미 있으면 덮지 않는다.
 */
@Configuration
public class StaticCacheConfig implements WebMvcConfigurer {

    private static final String LONG_CACHE =
            CacheControl.maxAge(Duration.ofDays(365)).cachePrivate().immutable().getHeaderValue();
    /** name-<MD5>.ext */
    private static final Pattern HASHED = Pattern.compile("(.+)-[0-9a-f]{32}(\\.[A-Za-z0-9]+)");

    private final ObjectProvider<ResourceUrlProvider> resourceUrls;

    public StaticCacheConfig(ObjectProvider<ResourceUrlProvider> resourceUrls) {
        this.resourceUrls = resourceUrls;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new HandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
                if (isCurrentHashedUrl(request.getRequestURI().substring(request.getContextPath().length()))) {
                    response.setHeader(HttpHeaders.CACHE_CONTROL, LONG_CACHE);
                }
                return true;
            }
        }).addPathPatterns("/css/**", "/js/**", "/icons/**");
    }

    /** 지금 파일의 해시가 붙은 주소인지. 없는 파일이나 옛 해시는 아니다. */
    private boolean isCurrentHashedUrl(String path) {
        Matcher hashed = HASHED.matcher(path);
        return hashed.matches()
                && path.equals(resourceUrls.getObject().getForLookupPath(hashed.group(1) + hashed.group(2)));
    }
}
