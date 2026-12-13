package com.medivault.backend;

import com.medivault.backend.model.User;
import com.medivault.backend.model.UserRole;
import com.medivault.backend.model.AuditLog;
import com.medivault.backend.model.Document;
import com.medivault.backend.model.Patient;
import com.medivault.backend.repository.AuditLogRepository;
import com.medivault.backend.repository.DocumentRepository;
import com.medivault.backend.repository.PatientRepository;
import com.medivault.backend.repository.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

// Account pages: register, sign in, sign out, password and activity history.
@Controller
public class AuthController {

    private final UserRepository userRepository;
    private final AuditLogRepository auditLogRepository;
    private final DocumentRepository documentRepository;
    private final Profiles profiles;
    private final PatientRepository patientRepository;
    private final AuditTrail audit;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();
    private final LoginLimiter loginLimiter = new LoginLimiter();

    public AuthController(UserRepository userRepository, AuditLogRepository auditLogRepository,
                          DocumentRepository documentRepository, Profiles profiles,
                          PatientRepository patientRepository,
                          AuditTrail audit) {
        this.userRepository = userRepository;
        this.auditLogRepository = auditLogRepository;
        this.documentRepository = documentRepository;
        this.profiles = profiles;
        this.patientRepository = patientRepository;
        this.audit = audit;
    }

    @GetMapping("/login")
    public String loginPage() {
        return "login";
    }

    @GetMapping("/doctor/login")
    public String doctorLoginPage(Model model) {
        model.addAttribute("doctorLogin", true);
        return "login";
    }

    @GetMapping("/register")
    public String registerPage(Model model) {
        model.addAttribute("registering", true);
        return "login";
    }

    @PostMapping("/register")
    public String register(@RequestParam String name, @RequestParam String email, @RequestParam String password,
                           @RequestParam String confirm, @ModelAttribute PatientDetails details,
                           HttpServletRequest request, Model model) {
        String cleanName = name.trim();
        String cleanEmail = email.trim().toLowerCase(Locale.ROOT);
        String problem;
        if (cleanName.isEmpty() || !cleanEmail.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$") || !isValidPassword(password)) {
            problem = "Name, a valid email, and a password of at least 8 characters are required.";
        } else if (cleanName.length() > 100 || cleanEmail.length() > 254) {
            problem = "Name or email is too long.";
        } else if (!password.equals(confirm)) {
            problem = "Passwords do not match.";
        } else if (!isDateOrBlank(details.dateOfBirth())) {
            problem = "Enter a valid date of birth.";
        } else if (userRepository.findByEmailIgnoreCase(cleanEmail).isPresent()) {
            problem = "An account with that email already exists.";
        } else {
            try {
                User user = userRepository.save(new User(cleanName, cleanEmail, passwordEncoder.encode(password), UserRole.PATIENT));
                store(details, user);
                return signIn(user, request);
            } catch (DataIntegrityViolationException exception) {
                problem = "An account with that email already exists.";
            }
        }
        model.addAttribute("registering", true);
        model.addAttribute("error", problem);
        model.addAttribute("name", name);
        model.addAttribute("email", email);
        return "login";
    }

    @PostMapping("/login")
    public String login(@RequestParam String email, @RequestParam String password,
                        HttpServletRequest request, Model model) {
        return signInAs(false, email, password, request, model);
    }

    @PostMapping("/doctor/login")
    public String doctorLogin(@RequestParam String email, @RequestParam String password,
                              HttpServletRequest request, Model model) {
        return signInAs(true, email, password, request, model);
    }

    // Both forms check the password the same way; each accepts only its own kind of account.
    private String signInAs(boolean doctorLogin, String email, String password,
                            HttpServletRequest request, Model model) {
        model.addAttribute("doctorLogin", doctorLogin);
        String cleanEmail = email.trim().toLowerCase(Locale.ROOT);
        String attemptKey = cleanEmail + "|" + request.getRemoteAddr();
        model.addAttribute("email", email);
        if (loginLimiter.isBlocked(attemptKey)) {
            model.addAttribute("error", "Too many failed attempts. Try again in 15 minutes.");
            return "login";
        }
        User user = userRepository.findByEmailIgnoreCase(cleanEmail).orElse(null);
        if (user == null || password.getBytes(StandardCharsets.UTF_8).length > 72
                || !passwordEncoder.matches(password, user.getPasswordHash())) {
            loginLimiter.recordFailure(attemptKey);
            model.addAttribute("error", "Incorrect email or password.");
            return "login";
        }
        loginLimiter.reset(attemptKey);
        if (doctorLogin != (user.getRole() == UserRole.DOCTOR)) {
            model.addAttribute("error", doctorLogin ? "This is not a doctor account. Use Patient Login."
                    : "This is a doctor account. Use Doctor Login.");
            return "login";
        }
        String next = signIn(user, request);
        if (doctorLogin) {
            audit.record(user, "DOCTOR_LOGIN", "users", user.getId(), null);
            return "redirect:/doctor";
        }
        return next;
    }

    @PostMapping("/logout")
    public String logout(HttpSession session) {
        session.invalidate();
        return "redirect:/login";
    }

    @GetMapping("/profile")
    public String profile(@RequestAttribute("me") User me, Model model) {
        model.addAttribute("patient", profiles.patient(me));
        return "profile";
    }

    // What a patient types in the medical details form.
    public record PatientDetails(String phone, String dateOfBirth, String gender, String bloodGroup, String address,
                                 String emergencyContactName, String emergencyContactPhone,
                                 String emergencyContactRelation, String allergies, String medicalHistory) {
    }

    @Transactional
    @PostMapping("/profile/details")
    public String saveDetails(@RequestAttribute("me") User me, @ModelAttribute PatientDetails details,
                              RedirectAttributes flash) {
        LocalDate birthday = null;
        String problem = null;
        try {
            if (blankToNull(details.dateOfBirth()) != null) {
                birthday = LocalDate.parse(details.dateOfBirth());
            }
        } catch (DateTimeParseException exception) {
            problem = "Enter a valid date of birth.";
        }
        if (birthday != null && birthday.isAfter(LocalDate.now())) {
            problem = "The date of birth cannot be in the future.";
        }
        if (tooLong(20, details.phone(), details.gender(), details.emergencyContactPhone())
                || tooLong(5, details.bloodGroup())
                || tooLong(50, details.emergencyContactRelation())
                || tooLong(255, details.emergencyContactName())
                || tooLong(500, details.address())
                || tooLong(2000, details.allergies(), details.medicalHistory())) {
            problem = "One of the details is too long.";
        }
        if (problem != null) {
            flash.addFlashAttribute("error", problem);
            return "redirect:/profile";
        }
        store(details, me);
        audit.record(me, "PATIENT_PROFILE_UPDATED", "users", me.getId(), null);
        flash.addFlashAttribute("notice", "Details saved.");
        return "redirect:/profile";
    }

    private void store(PatientDetails details, User user) {
        Patient patient = profiles.patient(user);
        String born = blankToNull(details.dateOfBirth());
        patient.updateDetails(born == null ? null : LocalDate.parse(born), blankToNull(details.gender()),
                blankToNull(details.bloodGroup()), blankToNull(details.address()),
                blankToNull(details.emergencyContactName()), blankToNull(details.emergencyContactPhone()),
                blankToNull(details.emergencyContactRelation()), blankToNull(details.allergies()),
                blankToNull(details.medicalHistory()));
        user.setPhone(blankToNull(details.phone()));
        userRepository.save(user);
        patient.copyContact(user);
        patientRepository.save(patient);
    }

    private static boolean isDateOrBlank(String value) {
        try {
            return blankToNull(value) == null || !LocalDate.parse(value.trim()).isAfter(LocalDate.now());
        } catch (DateTimeParseException exception) {
            return false;
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static boolean tooLong(int limit, String... values) {
        return Arrays.stream(values).anyMatch(value -> value != null && value.trim().length() > limit);
    }

    @GetMapping("/activity")
    @Transactional(readOnly = true)
    public String activity(@RequestAttribute("me") User me, Model model) {
        List<AuditLog> events = auditLogRepository.findVisibleTo(me.getId());
        List<Long> recordIds = events.stream().filter(e -> "healthrecords".equals(e.getResource()))
                .map(AuditLog::getResourceId).toList();
        model.addAttribute("events", events);
        model.addAttribute("titles", documentRepository.findAllById(recordIds).stream()
                .collect(Collectors.toMap(Document::getId, Document::getTitle)));
        return "activity";
    }

    @PostMapping("/profile/password")
    public String changePassword(@RequestAttribute("me") User me, @RequestParam String currentPassword,
                                 @RequestParam String newPassword, @RequestParam String confirm,
                                 HttpServletRequest request, RedirectAttributes flash) {
        String attemptKey = "password|" + me.getId();
        String problem = null;
        if (!isValidPassword(newPassword)) {
            problem = "The new password must be 8 to 72 characters.";
        } else if (!newPassword.equals(confirm)) {
            problem = "The new passwords do not match.";
        } else if (loginLimiter.isBlocked(attemptKey)) {
            problem = "Too many failed attempts. Try again in 15 minutes.";
        } else if (!passwordEncoder.matches(currentPassword, me.getPasswordHash())) {
            loginLimiter.recordFailure(attemptKey);
            problem = "The current password is not correct.";
        }
        if (problem != null) {
            flash.addFlashAttribute("error", problem);
        } else {
            loginLimiter.reset(attemptKey);
            me.setPasswordHash(passwordEncoder.encode(newPassword));
            userRepository.save(me);
            request.changeSessionId();
            flash.addFlashAttribute("notice", "Password changed.");
        }
        return me.getRole() == UserRole.DOCTOR ? "redirect:/doctor/profile" : "redirect:/profile";
    }

    // A new session id after sign-in stops session fixation.
    private static String signIn(User user, HttpServletRequest request) {
        request.getSession();
        request.changeSessionId();
        request.getSession().setAttribute("userId", user.getId());
        return "redirect:/";
    }

    private static boolean isValidPassword(String value) {
        return value.length() >= 8 && value.getBytes(StandardCharsets.UTF_8).length <= 72;
    }
}
