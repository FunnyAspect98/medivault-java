package com.medivault.backend;

import com.medivault.backend.model.Doctor;
import com.medivault.backend.model.DocumentShare;
import com.medivault.backend.model.Notification;
import com.medivault.backend.model.User;
import com.medivault.backend.model.UserRole;
import com.medivault.backend.repository.DoctorRepository;
import com.medivault.backend.repository.DocumentShareRepository;
import com.medivault.backend.repository.NotificationRepository;
import com.medivault.backend.repository.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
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
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

// The Doctor Portal. WebConfig only lets doctors reach these pages, apart from signing up.
@Controller
public class DoctorController {

    private final UserRepository userRepository;
    private final DoctorRepository doctorRepository;
    private final DocumentShareRepository shareRepository;
    private final NotificationRepository notificationRepository;
    private final SharingService sharing;
    private final AuditTrail audit;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    public DoctorController(UserRepository userRepository, DoctorRepository doctorRepository,
                            DocumentShareRepository shareRepository, NotificationRepository notificationRepository,
                            SharingService sharing, AuditTrail audit) {
        this.userRepository = userRepository;
        this.doctorRepository = doctorRepository;
        this.shareRepository = shareRepository;
        this.notificationRepository = notificationRepository;
        this.sharing = sharing;
        this.audit = audit;
    }

    // What a doctor types when signing up or editing the profile.
    public record DoctorForm(String name, String email, String phone, String specialization, String qualification,
                             String registrationNumber, String hospital, String experience) {
        public DoctorForm {
            name = clean(name);
            email = clean(email).toLowerCase(Locale.ROOT);
            phone = clean(phone);
            specialization = clean(specialization);
            qualification = clean(qualification);
            registrationNumber = clean(registrationNumber).toUpperCase(Locale.ROOT);
            hospital = clean(hospital);
            experience = clean(experience);
        }

        private static String clean(String value) {
            return Objects.requireNonNullElse(value, "").trim();
        }

        // Gives the first problem with the details every doctor can edit, or null.
        String professionalProblem() {
            if (!phone.matches("\\+?[0-9 ()-]{7,20}")) {
                return "Enter a valid phone number.";
            }
            if (specialization.isEmpty() || qualification.isEmpty() || hospital.isEmpty()) {
                return "Specialization, qualification and hospital are required.";
            }
            if (specialization.length() > 100 || qualification.length() > 100 || hospital.length() > 200) {
                return "Specialization, qualification or hospital is too long.";
            }
            if (!experience.matches("[0-9]{1,2}") || Integer.parseInt(experience) > 70) {
                return "Years of experience must be a number from 0 to 70.";
            }
            return null;
        }
    }

    @GetMapping("/doctor/register")
    public String registerPage() {
        return "doctor-register";
    }

    // One transaction: the user and the doctor rows are both saved, or neither.
    @Transactional
    @PostMapping("/doctor/register")
    public String register(@ModelAttribute("form") DoctorForm form, @RequestParam String password,
                           @RequestParam String confirm, HttpServletRequest request, Model model) {
        String problem = registrationProblem(form, password, confirm);
        if (problem != null) {
            model.addAttribute("error", problem);
            return "doctor-register";
        }
        User user = new User(form.name(), form.email(), passwordEncoder.encode(password), UserRole.DOCTOR);
        user.setPhone(form.phone());
        userRepository.save(user);
        Doctor doctor = new Doctor(user);
        doctor.register(form.registrationNumber());
        doctor.updateProfile(form.specialization(), form.qualification(), form.hospital(),
                Integer.valueOf(form.experience()));
        doctorRepository.save(doctor);
        audit.record(user, "DOCTOR_REGISTERED", "users", user.getId(), null);
        request.getSession();
        request.changeSessionId();
        request.getSession().setAttribute("userId", user.getId());
        return "redirect:/doctor";
    }

    @GetMapping("/doctor")
    public String dashboard(@RequestAttribute("me") User me, Model model) {
        Instant now = Instant.now();
        List<DocumentShare> all = shareRepository.findAllByDoctorUserIdOrderByGrantedAtDesc(me.getId());
        List<DocumentShare> active = all.stream().filter(share -> share.isActive(now)).toList();
        sharing.warnAboutExpiry(active);
        model.addAttribute("patientCount", active.stream().map(DocumentShare::getPatientNumber).distinct().count());
        model.addAttribute("recordCount", active.size());
        model.addAttribute("recent", active.stream().limit(5).toList());
        model.addAttribute("revoked", all.stream()
                .filter(share -> share.getRevokedAt() != null)
                .sorted(Comparator.comparing(DocumentShare::getRevokedAt).reversed())
                .limit(5).toList());
        return "doctor-dashboard";
    }

    // Only records with an active permission are listed.
    @GetMapping("/doctor/records")
    public String records(@RequestAttribute("me") User me, @RequestParam(defaultValue = "") String search,
                          @RequestParam(defaultValue = "") String category, Model model) {
        String term = search.trim().toLowerCase(Locale.ROOT);
        model.addAttribute("shares", shareRepository.findAllByDoctorUserIdOrderByGrantedAtDesc(me.getId()).stream()
                .filter(share -> share.isActive(Instant.now()))
                .filter(share -> category.isEmpty() || share.getDocument().getCategory().equals(category))
                .filter(share -> (share.getPatient().getName() + " " + share.getDocument().getTitle())
                        .toLowerCase(Locale.ROOT).contains(term))
                .toList());
        model.addAttribute("search", search);
        model.addAttribute("category", category);
        return "doctor-records";
    }

    @Transactional
    @GetMapping("/doctor/notifications")
    public String notifications(@RequestAttribute("me") User me, Model model) {
        sharing.warnAboutExpiry(shareRepository.findAllByDoctorUserIdOrderByGrantedAtDesc(me.getId()).stream()
                .filter(share -> share.isActive(Instant.now())).toList());
        List<Notification> latest = notificationRepository.findTop50ByUserIdOrderByCreatedAtDesc(me.getId());
        // Remember which were new before marking them as read.
        model.addAttribute("fresh", latest.stream().filter(note -> !note.isRead()).toList());
        model.addAttribute("notes", latest);
        latest.forEach(Notification::markRead);
        model.addAttribute("unread", 0);
        return "doctor-notifications";
    }

    @GetMapping("/doctor/profile")
    public String profilePage(@RequestAttribute("me") User me, Model model) {
        model.addAttribute("doctor", profile(me));
        return "doctor-profile";
    }

    // Name, email, role, doctor ID and registration number cannot be changed here.
    @Transactional
    @PostMapping("/doctor/profile")
    public String updateProfile(@RequestAttribute("me") User me, @ModelAttribute("form") DoctorForm form,
                                RedirectAttributes flash) {
        String problem = form.professionalProblem();
        if (problem != null) {
            flash.addFlashAttribute("error", problem);
            return "redirect:/doctor/profile";
        }
        Doctor doctor = profile(me);
        doctor.updateProfile(form.specialization(), form.qualification(), form.hospital(),
                Integer.valueOf(form.experience()));
        doctorRepository.save(doctor);
        me.setPhone(form.phone());
        userRepository.save(me);
        audit.record(me, "DOCTOR_PROFILE_UPDATED", "users", me.getId(), null);
        flash.addFlashAttribute("notice", "Profile updated.");
        return "redirect:/doctor/profile";
    }

    private Doctor profile(User me) {
        return doctorRepository.findByUserId(me.getId()).orElseThrow(() -> WebUtils.notFound("Doctor not found."));
    }

    private String registrationProblem(DoctorForm form, String password, String confirm) {
        if (form.name().isEmpty() || form.name().length() > 100
                || !form.email().matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$") || form.email().length() > 254) {
            return "Enter your full name and a valid email address.";
        }
        if (password.length() < 8 || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            return "The password must be 8 to 72 characters.";
        }
        if (!password.equals(confirm)) {
            return "Passwords do not match.";
        }
        if (!form.registrationNumber().matches("[A-Z0-9/ -]{4,50}")) {
            return "Enter your medical registration number.";
        }
        String professional = form.professionalProblem();
        if (professional != null) {
            return professional;
        }
        if (userRepository.findByEmailIgnoreCase(form.email()).isPresent()) {
            return "An account with that email already exists.";
        }
        if (doctorRepository.existsByRegistrationNumberIgnoreCase(form.registrationNumber())) {
            return "That registration number is already in use.";
        }
        return null;
    }
}
