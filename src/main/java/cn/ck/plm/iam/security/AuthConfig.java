/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.iam.security;

import cn.ck.plm.permission.web.PermissionInterceptor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import jakarta.annotation.PostConstruct;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Web MVC 配置 —— 注册认证拦截器并设置白名单、静态资源映射。
 */
@Configuration
public class AuthConfig implements WebMvcConfigurer {

    private static final Logger log = LoggerFactory.getLogger(AuthConfig.class);

    private final AuthInterceptor authInterceptor;
    private final PermissionInterceptor permissionInterceptor;

    @Value("${plm.storage.base-path}")
    private String rawBasePath;

    private Path basePath;

    public AuthConfig(AuthInterceptor authInterceptor, PermissionInterceptor permissionInterceptor) {
        this.authInterceptor = authInterceptor;
        this.permissionInterceptor = permissionInterceptor;
    }

    @PostConstruct
    void initBasePath() {
        this.basePath = Paths.get(rawBasePath).toAbsolutePath().normalize();
        log.info("文件存储根目录: {}", basePath);
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(authInterceptor)
                .addPathPatterns("/api/**")
                .excludePathPatterns(
                        "/api/auth/login",
                        "/api/auth/logout",
                        "/api/auth/verify",
                        // Creo 插件 token 校验：控制器内自行解析 Bearer token 并返回统一响应体
                        "/api/auth/validate",
                        "/api/tenants/register",
                        "/api/notifications/**",
                        // ckfiles / attachments 不再整段放行：只有 GET/HEAD（预览、下载、GLB 流）匿名可读，
                        // 由 AuthInterceptor 按请求方法判断。上传若匿名，CKFile 会落到默认租户，
                        // 之后按当前租户查不到 → CAD 转换报"源文件不存在"（2026-10-23）。
                        // CAD 转换器回调：调用方是转换器进程，没有用户会话。
                        // 不走 token 校验，改用服务间共享令牌在控制器内校验（见 CadConvertCallbackController）。
                        "/api/internal/cad/**",
                        // 二维图纸转换器回调/源件：同上，控制器内用共享令牌 + 签名双重校验
                        "/api/internal/drawing/**",
                        "/error"
                );
        // 权限拦截器：仅处理带 @RequirePermission 的 Controller 方法（注册在认证之后，确保上下文已设置）
        registry.addInterceptor(permissionInterceptor)
                .addPathPatterns("/api/**");
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        // 文件路径格式：/{tenantOid}/{category}/{uuid}.ext
        // 直接映射 basePath 作为静态资源根目录
        String location = basePath.toUri().toString();
        if (!location.endsWith("/")) location += "/";
        log.info("文件资源映射: /** -> {}", location);
        registry.addResourceHandler("/**")
                .addResourceLocations(location)
                .setCachePeriod(0);
    }
}
