package com.medivault.backend;

import com.medivault.backend.model.AuditLog;
import com.medivault.backend.model.User;
import com.medivault.backend.model.UserRole;
import com.medivault.backend.repository.AuditLogRepository;
import com.medivault.backend.repository.DocumentShareRepository;
import com.medivault.backend.repository.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.Instant;
import java.util.Objects;

// Lets an administrator approve doctors and manage roles.
@Controller
public class AdminController {

    private final UserRepository userRepository;
    private final AuditLogRepository auditLogRepository;
    private final DocumentShareRepository shareRepository;

    public AdminController(UserRepository userRepository, AuditLogRepository auditLogRepository,
                           DocumentShareRepository shareRepository) {
        this.userRepository = userRepository;
        this.auditLogRepository = auditLogRepository;
        this.shareRepository = shareRepository;
    }

    @GetMapping("/users")
    public String users(@RequestAttribute("me") User me, Model model) {
        requireAdmin(me);
        model.addAttribute("users", userRepository.findAll());
        model.addAttribute("roles", UserRole.values());
        return "users";
    }

    @Transactional
    @PostMapping("/users/{id}/role")
    public String setRole(@RequestAttribute("me") User me, @PathVariable Long id, @RequestParam UserRole role,
                          RedirectAttributes flash) {
        requireAdmin(me);
        User target = userRepository.findById(id).orElseThrow(() -> WebUtils.notFound("User not found."));
        if (Objects.equals(me.getId(), id) && role != UserRole.ADMINISTRATOR) {
            flash.addFlashAttribute("error", "You cannot remove your own administrator access.");
            return "redirect:/users";
        }
        // If someone stops being a doctor, remove their access.
        if (target.getRole() == UserRole.DOCTOR && role != UserRole.DOCTOR) {
            shareRepository.findAllByRecipientIdOrderByConsentedAtDesc(id).stream()
                    .filter(share -> share.isActive(Instant.now()))
                    .forEach(share -> share.revoke(Instant.now()));
        }
        target.setRole(role);
        userRepository.save(target);
        auditLogRepository.save(new AuditLog("ROLE_CHANGED", me, null, Instant.now(), "Administrator changed a user role."));
        flash.addFlashAttribute("notice", "Role updated.");
        return "redirect:/users";
    }

    private static void requireAdmin(User user) {
        if (user.getRole() != UserRole.ADMINISTRATOR) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Administrator access required.");
        }
    }
}
