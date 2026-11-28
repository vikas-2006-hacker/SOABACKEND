package com.klef.soa.sdp.security;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.beans.factory.annotation.Autowired;

import com.klef.soa.sdp.entity.Student;
import com.klef.soa.sdp.repository.StudentRepository;
import com.klef.soa.sdp.client.FacultyAuthClient;
import feign.FeignException;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final StudentRepository studentRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;
    private final FacultyAuthClient facultyAuthClient;

    @Autowired
    public AuthController(StudentRepository studentRepository,
                          PasswordEncoder passwordEncoder,
                          JwtUtil jwtUtil,
                          FacultyAuthClient facultyAuthClient) {
        this.studentRepository = studentRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtUtil = jwtUtil;
        this.facultyAuthClient = facultyAuthClient;
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(@Valid @RequestBody LoginRequest request) {
        Student user = studentRepository.findByEmail(request.getEmail()).orElse(null);

        if (user == null || "FACULTY".equalsIgnoreCase(user.getRole())) {
            return ResponseEntity.ok(callFaculty(() -> facultyAuthClient.login(request)));
        }

        if (user == null || user.getPassword() == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body("Invalid email or password");
        }

        boolean validPassword = passwordEncoder.matches(request.getPassword(), user.getPassword());

        // One-time migration support for students created before BCrypt was enabled.
        if (!validPassword && !user.getPassword().startsWith("$2a$")
                && !user.getPassword().startsWith("$2b$")
                && !user.getPassword().startsWith("$2y$")
                && request.getPassword().equals(user.getPassword())) {
            user.setPassword(passwordEncoder.encode(request.getPassword()));
            studentRepository.save(user);
            validPassword = true;
        }

        if (!validPassword) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body("Invalid email or password");
        }

        String role = user.getRole() == null || user.getRole().isBlank()
                ? "STUDENT" : user.getRole().toUpperCase();

        String token = jwtUtil.generateToken(user.getEmail(), role);
        return ResponseEntity.ok(new LoginResponse(token, "Bearer", user.getEmail(), role));
    }

    @PostMapping("/mfa/setup")
    public ResponseEntity<MfaSetupResponse> setupMfa(@Valid @RequestBody MfaChallengeRequest request) {
        return ResponseEntity.ok(callFaculty(() -> facultyAuthClient.setup(request)));
    }

    @PostMapping("/mfa/verify")
    public ResponseEntity<?> verifyMfa(@Valid @RequestBody MfaVerificationRequest request) {
        FacultyMfaVerifiedResponse result = callFaculty(() -> facultyAuthClient.verify(request));
        if (!"SUCCESS".equals(result.status())) {
            HttpStatus status = "RATE_LIMITED".equals(result.status()) ? HttpStatus.TOO_MANY_REQUESTS : HttpStatus.UNAUTHORIZED;
            return ResponseEntity.status(status).body("EXPIRED".equals(result.status()) ? "MFA challenge expired. Sign in again." : "Invalid MFA code or challenge.");
        }
        String token = jwtUtil.generateToken(result.email(), "FACULTY");
        return ResponseEntity.ok(new LoginResponse(token, "Bearer", result.email(), "FACULTY"));
    }

    @PostMapping("/register")
    public ResponseEntity<?> register(@Valid @RequestBody RegisterRequest request) {
        String email = request.getEmail().trim().toLowerCase();
        if (studentRepository.existsByEmail(email)) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body("An account with this email already exists");
        }
        Student user = new Student();
        user.setName(request.getName().trim());
        user.setEmail(email);
        user.setAge(18);
        user.setDepartment("GENERAL");
        user.setContact("");
        user.setPassword(passwordEncoder.encode(request.getPassword()));
        user.setRole("STUDENT");
        user.setStatus("ACTIVE");
        studentRepository.save(user);
        return ResponseEntity.status(HttpStatus.CREATED).body("Account created. You can now sign in.");
    }

    @PostMapping("/refresh")
    public ResponseEntity<?> refresh(
            @RequestBody(required = false) java.util.Map<String, String> request,
            @RequestHeader(value = "Authorization", required = false) String authHeader) {
        String token = null;
        if (request != null && request.containsKey("token")) {
            token = request.get("token");
        }
        if ((token == null || token.isBlank()) && authHeader != null && authHeader.startsWith("Bearer ")) {
            token = authHeader.substring(7);
        }
        if (token == null || token.isBlank()) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body("Token is required for refresh");
        }
        try {
            String newToken = jwtUtil.refreshToken(token.trim());
            String email = jwtUtil.extractUsername(newToken);
            String role = jwtUtil.extractRole(newToken);

            Student user = studentRepository.findByEmail(email).orElse(null);
            if (user != null && "INACTIVE".equalsIgnoreCase(user.getStatus())) {
                return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("User account is inactive");
            }

            return ResponseEntity.ok(new LoginResponse(newToken, "Bearer", email, role));
        } catch (Exception ex) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("Invalid or expired token");
        }
    }

    @PostMapping("/change-password")
    public ResponseEntity<?> changePassword(
            @RequestBody java.util.Map<String, String> payload,
            org.springframework.security.core.Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("Authentication required");
        }
        String oldPassword = payload.get("oldPassword");
        String newPassword = payload.get("newPassword");
        if (oldPassword == null || newPassword == null || newPassword.length() < 8) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body("New password must be at least 8 characters long");
        }
        Student student = studentRepository.findByEmail(authentication.getName()).orElse(null);
        if (student == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body("User account not found");
        }
        if (!passwordEncoder.matches(oldPassword, student.getPassword())) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body("Current password is incorrect");
        }
        student.setPassword(passwordEncoder.encode(newPassword));
        studentRepository.save(student);
        return ResponseEntity.ok(java.util.Map.of("message", "Password changed successfully"));
    }

    private <T> T callFaculty(java.util.function.Supplier<T> action) {
        try { return action.get(); }
        catch (FeignException exception) {
            if (exception.status() == 401) throw new org.springframework.web.server.ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid email or password / MFA challenge");
            if (exception.status() == 403) throw new org.springframework.web.server.ResponseStatusException(HttpStatus.FORBIDDEN, "Faculty account is inactive. Contact an administrator.");
            throw new org.springframework.web.server.ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Faculty authentication service is unavailable.");
        }
    }
}
