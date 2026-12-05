package com.travelpal.service;

import com.travelpal.entity.User;
import com.travelpal.repository.UserRepository;
import com.travelpal.web.RegisterForm;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.util.NoSuchElementException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ActiveProfiles("test")
@SpringBootTest
@Transactional
class UserServiceTest {

    @Autowired
    private UserService userService;

    @Autowired
    private UserRepository userRepository;

    @Test
    void registerNormalizesEmailAndChecksExistingUser() {
        RegisterForm form = new RegisterForm();
        form.setUsername("  domagoj  ");
        form.setEmail("  Domagoj@Example.COM  ");
        form.setPassword("secret123");
        form.setConfirmPassword("secret123");

        userService.register(form);

        assertThat(userService.usernameTaken("domagoj")).isTrue();
        assertThat(userService.emailTaken("DOMAGOJ@example.com")).isTrue();
        assertThat(userService.userExists("domagoj")).isTrue();
        assertThat(userService.userExists("domagoj@example.com")).isTrue();
        assertThat(userService.userExists("nobody@example.com")).isFalse();

        User saved = userService.getRequiredUser("domagoj");
        assertThat(saved.getEmail()).isEqualTo("domagoj@example.com");
    }

    @Test
    void loadUserByUsernameSupportsBothUsernameAndEmail() {
        User user = new User();
        user.setUsername("ana_test");
        user.setEmail("ana@travelpal.test");
        user.setPasswordHash("{noop}pass123");
        user.setRole(User.Role.USER);
        userRepository.save(user);

        UserDetails byUsername = userService.loadUserByUsername("ana_test");
        UserDetails byEmail = userService.loadUserByUsername("ANA@travelpal.test");

        assertThat(byUsername.getUsername()).isEqualTo("ana_test");
        assertThat(byEmail.getUsername()).isEqualTo("ana_test");
    }

    @Test
    void unknownUserThrowsExpectedExceptions() {
        assertThatThrownBy(() -> userService.loadUserByUsername("missing_user"))
                .isInstanceOf(UsernameNotFoundException.class);
        assertThatThrownBy(() -> userService.getRequiredUser("missing_user"))
                .isInstanceOf(NoSuchElementException.class);
    }
}