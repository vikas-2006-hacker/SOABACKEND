package com.klef.soa.sdp.security;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;

import feign.FeignException;
import feign.Request;
import feign.Response;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;
import com.klef.soa.sdp.client.FacultyAuthClient;

import com.klef.soa.sdp.entity.Student;
import com.klef.soa.sdp.repository.StudentRepository;

@ExtendWith(MockitoExtension.class)
class AuthControllerMfaTest {
    @Mock StudentRepository studentRepository;
    @Mock PasswordEncoder passwordEncoder;
    JwtUtil jwtUtil = new JwtUtil();
    @Mock FacultyAuthClient facultyAuthClient;

    @BeforeEach void configureJwt() {
        ReflectionTestUtils.setField(jwtUtil, "secret", "TestSecretKeyForFacultyServiceJwtSigning2026");
        ReflectionTestUtils.setField(jwtUtil, "expirationMs", 60000L);
    }

    private AuthController controller() {
        return new AuthController(studentRepository, passwordEncoder, jwtUtil, facultyAuthClient);
    }
    private LoginRequest login(String email) {
        LoginRequest request = new LoginRequest(); request.setEmail(email); request.setPassword("correct-password"); return request;
    }
    private Student account(String role) {
        Student student = new Student(); student.setId(9L); student.setEmail("person@example.edu");
        student.setPassword("encoded"); student.setRole(role); return student;
    }

    @Test void studentGetsJwtWithoutMfa() {
        Student student = account("STUDENT");
        when(studentRepository.findByEmail(student.getEmail())).thenReturn(Optional.of(student));
        when(passwordEncoder.matches("correct-password", "encoded")).thenReturn(true);
        ResponseEntity<?> response = controller().login(login(student.getEmail()));
        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertInstanceOf(LoginResponse.class, response.getBody());
        LoginResponse loginResponse = (LoginResponse) response.getBody();
        assertEquals("STUDENT", loginResponse.getRole());
        assertEquals(student.getEmail(), loginResponse.getEmail());
        assertTrue(jwtUtil.isTokenValid(loginResponse.getToken()));
        assertEquals(student.getEmail(), jwtUtil.extractUsername(loginResponse.getToken()));
        assertEquals("STUDENT", jwtUtil.extractRole(loginResponse.getToken()));
    }

    @Test void invalidStudentPasswordDoesNotIssueJwt() {
        Student student = account("STUDENT");
        when(studentRepository.findByEmail(student.getEmail())).thenReturn(Optional.of(student));
        when(passwordEncoder.matches("correct-password", "encoded")).thenReturn(false);

        ResponseEntity<?> response = controller().login(login(student.getEmail()));

        assertEquals(HttpStatus.UNAUTHORIZED, response.getStatusCode());
        assertFalse(response.getBody() instanceof LoginResponse);
    }

    @Test void unknownEmailUsesFacultyAuthAndReturnsUnauthorizedWhenNotFound() {
        Request request = Request.create(
                Request.HttpMethod.POST,
                "http://faculty-service/api/auth/login",
                Map.of(),
                null,
                StandardCharsets.UTF_8);
        Response response = Response.builder()
                .status(HttpStatus.UNAUTHORIZED.value())
                .reason("Unauthorized")
                .headers(Map.of())
                .request(request)
                .build();
        when(studentRepository.findByEmail("person@example.edu")).thenReturn(Optional.empty());
        when(facultyAuthClient.login(any()))
                .thenThrow(FeignException.errorStatus("FacultyAuthClient#login", response));

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> controller().login(login("person@example.edu")));

        assertEquals(HttpStatus.UNAUTHORIZED, exception.getStatusCode());
    }

    @Test void adminGetsJwtWithoutMfa() {
        Student admin = account("ADMIN");
        when(studentRepository.findByEmail(admin.getEmail())).thenReturn(Optional.of(admin));
        when(passwordEncoder.matches("correct-password", "encoded")).thenReturn(true);
        ResponseEntity<?> response = controller().login(login(admin.getEmail()));
        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertInstanceOf(LoginResponse.class, response.getBody());
        assertEquals("ADMIN", jwtUtil.extractRole(((LoginResponse) response.getBody()).getToken()));
    }

    @Test void facultyGetsChallengeInsteadOfJwtUntilMfa() {
        Student faculty = account("FACULTY");
        when(studentRepository.findByEmail(faculty.getEmail())).thenReturn(Optional.of(faculty));
        MfaChallengeResponse challenge = new MfaChallengeResponse(true, true, "challenge-id");
        when(facultyAuthClient.login(any())).thenReturn(challenge);
        ResponseEntity<?> response = controller().login(login(faculty.getEmail()));
        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(challenge, response.getBody());
        assertInstanceOf(MfaChallengeResponse.class, response.getBody());
    }

    @Test void validFacultyMfaIsTheOnlyPathToFacultyJwt() {
        Student faculty = account("FACULTY");
        when(facultyAuthClient.verify(any())).thenReturn(new FacultyMfaVerifiedResponse("SUCCESS", faculty.getEmail()));
        MfaVerificationRequest request = new MfaVerificationRequest();
        request.setChallengeId("challenge-id"); request.setCode("123456");
        ResponseEntity<?> response = controller().verifyMfa(request);
        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertInstanceOf(LoginResponse.class, response.getBody());
        assertEquals("FACULTY", jwtUtil.extractRole(((LoginResponse) response.getBody()).getToken()));
    }

    @Test void invalidFacultyMfaDoesNotIssueJwt() {
        when(facultyAuthClient.verify(any())).thenReturn(new FacultyMfaVerifiedResponse("INVALID", null));
        MfaVerificationRequest request = new MfaVerificationRequest();
        request.setChallengeId("challenge-id"); request.setCode("111111");
        ResponseEntity<?> response = controller().verifyMfa(request);
        assertEquals(HttpStatus.UNAUTHORIZED, response.getStatusCode());
        assertFalse(response.getBody() instanceof LoginResponse);
    }

    @Test void registrationAlwaysCreatesStudentRole() {
        RegisterRequest request = new RegisterRequest();
        request.setName("New User"); request.setEmail("new@example.edu"); request.setPassword("password123");
        when(studentRepository.existsByEmail("new@example.edu")).thenReturn(false);
        when(passwordEncoder.encode("password123")).thenReturn("encoded-password");
        when(studentRepository.save(any(Student.class))).thenAnswer(call -> call.getArgument(0));
        ResponseEntity<?> response = controller().register(request);
        assertEquals(HttpStatus.CREATED, response.getStatusCode());
        var saved = org.mockito.ArgumentCaptor.forClass(Student.class);
        verify(studentRepository).save(saved.capture());
        assertEquals("STUDENT", saved.getValue().getRole());
    }

    @Test void adminLoginSucceedsAndGeneratesAdminJwt() {
        Student admin = account("ADMIN");
        admin.setEmail("admin@gmail.com");
        when(studentRepository.findByEmail("admin@gmail.com")).thenReturn(Optional.of(admin));
        when(passwordEncoder.matches("admin123", "encoded")).thenReturn(true);

        LoginRequest req = new LoginRequest();
        req.setEmail("admin@gmail.com");
        req.setPassword("admin123");

        ResponseEntity<?> response = controller().login(req);
        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertInstanceOf(LoginResponse.class, response.getBody());
        LoginResponse lr = (LoginResponse) response.getBody();
        assertEquals("ADMIN", lr.getRole());
        assertEquals("ADMIN", jwtUtil.extractRole(lr.getToken()));
    }

    @Test void invalidPasswordReturnsUnauthorized() {
        Student student = account("STUDENT");
        when(studentRepository.findByEmail(student.getEmail())).thenReturn(Optional.of(student));
        when(passwordEncoder.matches("wrong-password", "encoded")).thenReturn(false);

        LoginRequest req = new LoginRequest();
        req.setEmail(student.getEmail());
        req.setPassword("wrong-password");

        ResponseEntity<?> response = controller().login(req);
        assertEquals(HttpStatus.UNAUTHORIZED, response.getStatusCode());
    }

    @Test void refreshTokenWithValidTokenSucceeds() {
        String token = jwtUtil.generateToken("student@example.edu", "STUDENT");
        Student student = account("STUDENT");
        student.setEmail("student@example.edu");
        student.setStatus("ACTIVE");
        when(studentRepository.findByEmail("student@example.edu")).thenReturn(Optional.of(student));

        ResponseEntity<?> response = controller().refresh(Map.of("token", token), null);
        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertInstanceOf(LoginResponse.class, response.getBody());
        LoginResponse lr = (LoginResponse) response.getBody();
        assertEquals("student@example.edu", lr.getEmail());
        assertEquals("STUDENT", lr.getRole());
    }

    @Test void refreshTokenWithInvalidTokenReturnsUnauthorized() {
        ResponseEntity<?> response = controller().refresh(Map.of("token", "invalid.jwt.token"), null);
        assertEquals(HttpStatus.UNAUTHORIZED, response.getStatusCode());
    }

    @Test void changePasswordSucceedsWithValidCredentials() {
        Student student = account("STUDENT");
        student.setEmail("user@example.edu");
        student.setPassword("current-encoded");
        when(studentRepository.findByEmail("user@example.edu")).thenReturn(Optional.of(student));
        when(passwordEncoder.matches("oldPass123", "current-encoded")).thenReturn(true);
        when(passwordEncoder.encode("newPassword123")).thenReturn("new-encoded");

        var auth = new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
                "user@example.edu", null, java.util.Collections.emptyList());

        ResponseEntity<?> response = controller().changePassword(
                Map.of("oldPassword", "oldPass123", "newPassword", "newPassword123"), auth);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        verify(studentRepository).save(student);
        assertEquals("new-encoded", student.getPassword());
    }

    @Test void changePasswordFailsWithIncorrectCurrentPassword() {
        Student student = account("STUDENT");
        student.setEmail("user@example.edu");
        student.setPassword("current-encoded");
        when(studentRepository.findByEmail("user@example.edu")).thenReturn(Optional.of(student));
        when(passwordEncoder.matches("wrongOldPass", "current-encoded")).thenReturn(false);

        var auth = new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
                "user@example.edu", null, java.util.Collections.emptyList());

        ResponseEntity<?> response = controller().changePassword(
                Map.of("oldPassword", "wrongOldPass", "newPassword", "newPassword123"), auth);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals("Current password is incorrect", response.getBody());
    }

    @Test void changePasswordFailsWithShortNewPassword() {
        var auth = new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
                "user@example.edu", null, java.util.Collections.emptyList());

        ResponseEntity<?> response = controller().changePassword(
                Map.of("oldPassword", "oldPass123", "newPassword", "short"), auth);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals("New password must be at least 8 characters long", response.getBody());
    }
}
