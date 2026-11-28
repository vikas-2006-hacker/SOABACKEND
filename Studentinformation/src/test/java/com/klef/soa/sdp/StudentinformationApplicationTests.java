package com.klef.soa.sdp;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.klef.soa.sdp.entity.Student;
import com.klef.soa.sdp.repository.StudentRepository;
import com.klef.soa.sdp.security.LoginResponse;
import com.klef.soa.sdp.security.JwtUtil;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class StudentinformationApplicationTests {
	@Autowired MockMvc mockMvc;
	@Autowired ObjectMapper objectMapper;
	@Autowired StudentRepository studentRepository;
	@Autowired PasswordEncoder passwordEncoder;
	@Autowired JwtUtil jwtUtil;

	@Test
	void contextLoads() {
	}

	@Test
	void actuatorHealthIsPublicAndRedacted() throws Exception {
		mockMvc.perform(get("/actuator/health"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("UP"))
				.andExpect(jsonPath("$.components").doesNotExist());
	}

	@Test
	void registrationCreatesBcryptStudentWithoutJwt() throws Exception {
		String email = testEmail();
		try {
			mockMvc.perform(registration(email, "StrongPass123"))
					.andExpect(status().isCreated());

			Student saved = studentRepository.findByEmail(email).orElseThrow();
			org.junit.jupiter.api.Assertions.assertEquals("STUDENT", saved.getRole());
			org.junit.jupiter.api.Assertions.assertNotEquals("StrongPass123", saved.getPassword());
			org.junit.jupiter.api.Assertions.assertTrue(passwordEncoder.matches("StrongPass123", saved.getPassword()));
		} finally {
			deleteTestStudent(email);
		}
	}

	@Test
	void registrationIgnoresAStaleBearerToken() throws Exception {
		String email = testEmail();
		try {
			mockMvc.perform(registration(email, "StrongPass123")
					.header("Authorization", "Bearer stale-invalid-token"))
					.andExpect(status().isCreated());
		} finally {
			deleteTestStudent(email);
		}
	}

	@Test
	void duplicateRegistrationReturnsConflict() throws Exception {
		String email = testEmail();
		try {
			mockMvc.perform(registration(email, "StrongPass123"))
					.andExpect(status().isCreated());
			mockMvc.perform(registration(email, "AnotherPass123"))
					.andExpect(status().isConflict());
		} finally {
			deleteTestStudent(email);
		}
	}

	@Test
	void registeredStudentCanLogInAndReceivesValidStudentJwt() throws Exception {
		String email = testEmail();
		try {
			mockMvc.perform(registration(email, "StrongPass123"))
					.andExpect(status().isCreated());

			MvcResult result = mockMvc.perform(login(email, "StrongPass123"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.tokenType").value("Bearer"))
					.andExpect(jsonPath("$.email").value(email))
					.andExpect(jsonPath("$.role").value("STUDENT"))
					.andReturn();

			LoginResponse response = objectMapper.readValue(
					result.getResponse().getContentAsString(), LoginResponse.class);
			org.junit.jupiter.api.Assertions.assertTrue(jwtUtil.isTokenValid(response.getToken()));
			org.junit.jupiter.api.Assertions.assertEquals(email, jwtUtil.extractUsername(response.getToken()));
			org.junit.jupiter.api.Assertions.assertEquals("STUDENT", jwtUtil.extractRole(response.getToken()));

			mockMvc.perform(login(email, "WrongPass123"))
					.andExpect(status().isUnauthorized());
		} finally {
			deleteTestStudent(email);
		}
	}

	@Test
	void invalidRegistrationPayloadReturnsFieldValidationErrors() throws Exception {
		mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/auth/register")
				.contentType(MediaType.APPLICATION_JSON).content("{}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.validationErrors.email").exists());
	}

	@Test
	void protectedStudentRouteRejectsAnonymousAndAcceptsValidJwt() throws Exception {
		mockMvc.perform(get("/api/students"))
				.andExpect(status().isUnauthorized());
		mockMvc.perform(post("/api/auth/mfa/unknown").contentType(MediaType.APPLICATION_JSON).content("{}"))
				.andExpect(status().isUnauthorized());

		String token = jwtUtil.generateToken("admin@example.test", "ADMIN");
		mockMvc.perform(get("/api/students").header("Authorization", "Bearer " + token))
				.andExpect(status().isOk());
	}

	private MockHttpServletRequestBuilder registration(String email, String password) throws Exception {
		return post("/api/auth/register")
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsString(java.util.Map.of(
						"name", "Registration Test",
						"email", email,
						"password", password)));
	}

	private MockHttpServletRequestBuilder login(String email, String password) throws Exception {
		return post("/api/auth/login")
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsString(java.util.Map.of(
						"email", email,
						"password", password)));
	}

	private String testEmail() {
		return "registration-" + UUID.randomUUID() + "@example.test";
	}

	private void deleteTestStudent(String email) {
		studentRepository.findByEmail(email).ifPresent(studentRepository::delete);
	}

}
