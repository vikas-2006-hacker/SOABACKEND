package com.klef.soa.sdp.security;

import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.beans.factory.annotation.Value;

import com.klef.soa.sdp.entity.Student;
import com.klef.soa.sdp.repository.StudentRepository;

/** Creates and synchronizes the development admin account safely. */
@Configuration
public class DataInitializer {

    @Value("${EDUPULSE_DEV_ADMIN_EMAIL:${edupulse.dev.admin.email:admin@gmail.com}}")
    private String adminEmail;

    @Value("${EDUPULSE_DEV_ADMIN_NAME:${edupulse.dev.admin.name:EduPulse Admin}}")
    private String adminName;

    @Value("${EDUPULSE_DEV_ADMIN_PASSWORD:${edupulse.dev.admin.password:admin123}}")
    private String adminPassword;

    @Bean
    CommandLineRunner seedSecurityUsers(StudentRepository repository, PasswordEncoder encoder) {
        return args -> {
            if (adminEmail == null || adminEmail.isBlank()
                    || adminName == null || adminName.isBlank()
                    || adminPassword == null || adminPassword.isBlank()) {
                return;
            }

            String cleanEmail = adminEmail.trim().toLowerCase();
            var existingOpt = repository.findByEmail(cleanEmail);

            if (existingOpt.isEmpty()) {
                Student user = new Student();
                user.setName(adminName.trim());
                user.setEmail(cleanEmail);
                user.setAge(30);
                user.setDepartment("ADMINISTRATION");
                user.setContact("0000000000");
                user.setPassword(encoder.encode(adminPassword.trim()));
                user.setRole("ADMIN");
                user.setSemester(1);
                user.setAcademicYear("2025-2026");
                user.setStatus("ACTIVE");
                repository.save(user);
            } else {
                Student existing = existingOpt.get();
                boolean changed = false;

                if (!"ADMIN".equalsIgnoreCase(existing.getRole())) {
                    existing.setRole("ADMIN");
                    changed = true;
                }
                if (!"ACTIVE".equalsIgnoreCase(existing.getStatus())) {
                    existing.setStatus("ACTIVE");
                    changed = true;
                }

                // If password does not match configured dev admin password or is corrupted, sync it
                if (existing.getPassword() == null
                        || !encoder.matches(adminPassword.trim(), existing.getPassword())) {
                    existing.setPassword(encoder.encode(adminPassword.trim()));
                    changed = true;
                }

                if (changed) {
                    repository.save(existing);
                }
            }
        };
    }
}
