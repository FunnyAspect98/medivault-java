package com.medivault.backend;

import com.medivault.backend.model.User;
import com.medivault.backend.repository.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.support.RequestContextUtils;

import java.io.IOException;

// Rules shared by all pages: sign-in is required, and every page knows who is signed in.
@Configuration
@ControllerAdvice
public class WebConfig implements WebMvcConfigurer {

    private final UserRepository userRepository;

    public WebConfig(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new HandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
                    throws IOException {
                Long id = WebUtils.userId(request.getSession());
                User user = id == null ? null : userRepository.findById(id).orElse(null);
                if (user == null) {
                    response.sendRedirect("/login");
                    return false;
                }
                request.setAttribute("me", user);
                return true;
            }
        }).excludePathPatterns("/login", "/register", "/api/**", "/styles.css", "/logo.svg", "/error");
    }

    @ModelAttribute("me")
    public User me(HttpServletRequest request) {
        return (User) request.getAttribute("me");
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public String tooLarge(HttpServletRequest request) {
        RequestContextUtils.getOutputFlashMap(request).put("error", "The file must be 10 MB or smaller.");
        return "redirect:/upload";
    }
}
