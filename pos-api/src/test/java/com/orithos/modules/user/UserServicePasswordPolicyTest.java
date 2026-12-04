package com.orithos.modules.user;

import com.orithos.common.BusinessException;
import com.orithos.modules.user.entity.User;
import com.orithos.modules.user.mapper.RoleMapper;
import com.orithos.modules.user.mapper.UserMapper;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Account creation must enforce the same password policy as invite/reset flows. */
class UserServicePasswordPolicyTest {

    private final UserMapper users = mock(UserMapper.class);
    private final PasswordEncoder encoder = mock(PasswordEncoder.class);
    private final UserService service = new UserService(users, mock(RoleMapper.class), encoder);

    @Test
    void createRejectsShortPasswordBeforeWritingTheAccount() {
        BusinessException error = assertThrows(BusinessException.class,
                () -> service.create(newStaff(), "short"));

        assertEquals(40001, error.getCode());
        verify(users, never()).insert(any(User.class));
        verify(encoder, never()).encode(anyString());
    }

    @Test
    void createRejectsPasswordOver72Utf8Bytes() {
        String tooLong = "a".repeat(73);

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.create(newStaff(), tooLong));

        assertEquals(40001, error.getCode());
        verify(users, never()).insert(any(User.class));
    }

    @Test
    void createHashesAPasswordThatMeetsThePolicy() {
        when(encoder.encode("longenough1")).thenReturn("hash");
        when(users.insert(any(User.class))).thenReturn(1);

        User created = service.create(newStaff(), "longenough1");

        assertEquals("hash", created.getPasswordHash());
        verify(users).insert(created);
    }

    @Test
    void createRejectsMissingPassword() {
        BusinessException error = assertThrows(BusinessException.class,
                () -> service.create(newStaff(), null));

        assertEquals(40001, error.getCode());
        verify(users, never()).insert(any(User.class));
    }

    @Test
    void setPasswordRejectsShortPassword() {
        BusinessException error = assertThrows(BusinessException.class,
                () -> service.setPassword(7L, "short"));

        assertEquals(40001, error.getCode());
        verify(users, never()).updatePassword(any(), anyString());
    }

    private static User newStaff() {
        User user = new User();
        user.setVendorId(55L);
        user.setOutletId(1L);
        user.setName("Casey");
        user.setUsername("casey");
        return user;
    }
}
