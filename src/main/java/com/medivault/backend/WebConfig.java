package com.medivault.backend;

import com.medivault.backend.model.User;
import com.medivault.backend.model.UserRole;
import com.medivault.backend.repository.NotificationRepository;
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

// Who may open which page: sign-in is required, and doctors and patients have separate areas.
@Configuration
@ControllerAdvice
public class WebConfig implements WebMvcConfigurer {

    private final UserRepository userRepository;
    private final NotificationRepository notificationRepository;

    public WebConfig(UserRepository userRepository, NotificationRepository notificationRepository) {
        this.userRepository = userRepository;
        this.notificationRepository = notificationRepository;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new HandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
                    throws IOException {
                return allow(request, response);
            }
        }).excludePathPatterns("/login", "/register", "/doctor/login", "/doctor/register",
                "/api/**", "/styles.css", "/logo.svg", "/error");
    }

    private boolean allow(HttpServletRequest request, HttpServletResponse response) throws IOException {
        String path = request.getRequestURI();
        boolean doctorArea = path.equals("/doctor") || path.startsWith("/doctor/");
        Long id = WebUtils.userId(request.getSession());
        User user = id == null ? null : userRepository.findById(id).orElse(null);
        if (user == null) {
            response.sendRedirect(doctorArea ? "/doctor/login" : "/login");
            return false;
        }
        request.setAttribute("me", user);

        if (user.getRole() != UserRole.DOCTOR) {
            if (doctorArea) {
                response.sendError(HttpServletResponse.SC_FORBIDDEN);
                return false;
            }
            return true;
        }

        boolean shared = path.startsWith("/shares/") || path.equals("/shared");
        boolean account = path.equals("/logout") || path.equals("/profile/password");
        if (!doctorArea && !shared && !account) {
            response.sendRedirect("/doctor");
            return false;
        }
        request.setAttribute("unread", notificationRepository.countByUserIdAndReadFalse(user.getId()));
        return true;
    }

    @ModelAttribute("me")
    public User me(HttpServletRequest request) {
        return (User) request.getAttribute("me");
    }

    @ModelAttribute("unread")
    public Object unread(HttpServletRequest request) {
        return request.getAttribute("unread");
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public String tooLarge(HttpServletRequest request) {
        RequestContextUtils.getOutputFlashMap(request).put("error", "The file must be 10 MB or smaller.");
        return "redirect:/upload";
    }
}
