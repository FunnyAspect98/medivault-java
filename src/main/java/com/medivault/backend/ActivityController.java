package com.medivault.backend;

import com.medivault.backend.model.User;
import com.medivault.backend.repository.AuditLogRepository;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;

// Shows the activity history of the signed-in user.
@Controller
public class ActivityController {

    private final AuditLogRepository auditLogRepository;

    public ActivityController(AuditLogRepository auditLogRepository) {
        this.auditLogRepository = auditLogRepository;
    }

    @GetMapping("/activity")
    @Transactional(readOnly = true)
    public String activity(@RequestAttribute("me") User me, Model model) {
        model.addAttribute("events", auditLogRepository.findVisibleTo(me.getId()));
        return "activity";
    }
}
