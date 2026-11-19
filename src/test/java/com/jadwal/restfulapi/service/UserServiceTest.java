package com.jadwal.restfulapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.jadwal.restfulapi.dto.UserDTO;
import com.jadwal.restfulapi.model.Category;
import com.jadwal.restfulapi.model.User;
import com.jadwal.restfulapi.model.enums.Role;
import com.jadwal.restfulapi.repository.UserRepository;
import com.jadwal.restfulapi.util.PasswordHasherMatcher;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {

    @Mock private UserRepository userRepository;
    @Mock private PasswordHasherMatcher passwordMaker;
    @InjectMocks private UserService userService;

    private User existing;

    @BeforeEach
    void setUp() {
        existing = new User();
        existing.setId("u1");
        existing.setUsername("old");
        existing.setPassword("old-hash");
        existing.setRole(Role.PM);
        lenient().when(userRepository.save(any(User.class))).thenAnswer(i -> i.getArgument(0));
        lenient().when(passwordMaker.hashPassword(any())).thenAnswer(i -> "hash(" + i.getArgument(0) + ")");
    }

    @Test
    @DisplayName("Super Admin accounts are hidden from the user list and lookups")
    void superAdminsAreHidden() {
        User superAdmin = new User();
        superAdmin.setRole(Role.SUPERADMIN);
        when(userRepository.findAllByDeletedAtIsNull()).thenReturn(List.of(existing, superAdmin));
        when(userRepository.findByIdAndDeletedAtIsNull("s")).thenReturn(Optional.of(superAdmin));

        assertThat(userService.findAllUser()).containsExactly(existing);
        assertThat(userService.findUserById("s")).isEmpty();
    }

    @Test
    @DisplayName("createUser hashes the password and links the prodi")
    void create() {
        Category prodi = new Category();
        User created = userService.createUser(new UserDTO("Name", "Prodi Admin", "p", "newuser", "pw"), Role.PRODI, prodi);
        assertThat(created.getPassword()).isEqualTo("hash(pw)");
        assertThat(created.getProdiId()).isSameAs(prodi);
        assertThat(created.getCreatedAt()).isNotNull();
    }

    @Test
    @DisplayName("editUser without a password keeps the old hash -- with and without prodi")
    void editWithoutPasswordKeepsHash() {
        userService.editUser(existing, new UserDTO("N", "PM Admin", null, "renamed", null), Role.PM);
        assertThat(existing.getPassword()).isEqualTo("old-hash");
        assertThat(existing.getUsername()).isEqualTo("renamed");

        userService.editUser(existing, new UserDTO("N", "Prodi Admin", "p", "renamed", null), Role.PRODI, new Category());
        assertThat(existing.getPassword()).isEqualTo("old-hash");
        verify(passwordMaker, never()).hashPassword(any());
    }

    @Test
    @DisplayName("editUser with a password re-hashes it")
    void editWithPassword() {
        userService.editUser(existing, new UserDTO("N", "Prodi Admin", "p", "old", "new-pw"), Role.PRODI, new Category());
        assertThat(existing.getPassword()).isEqualTo("hash(new-pw)");
    }

    @Test
    @DisplayName("deleteUser only soft deletes")
    void softDelete() {
        userService.deleteUser(existing);
        assertThat(existing.getDeletedAt()).isNotNull();
        verify(userRepository, never()).delete(any());
    }
}
