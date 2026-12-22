package com.orithos.modules.sale;

import com.orithos.common.BusinessException;
import com.orithos.config.NativePosGate;
import com.orithos.modules.sale.dto.CheckoutRequest;
import com.orithos.modules.sale.dto.RefundRequest;
import com.orithos.modules.workspace.AuthorityEpochService;
import com.orithos.posapi.PosApiWebhookService;
import com.orithos.security.AuthUser;
import com.orithos.security.PermissionAccess;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class SaleControllerAuthorityTest {
    private final CheckoutService checkout = mock(CheckoutService.class);
    private final RefundService refunds = mock(RefundService.class);
    private final AuthorityEpochService authority = mock(AuthorityEpochService.class);
    private final SaleController controller = new SaleController(mock(SaleMapper.class), checkout,
            mock(NativePosGate.class), refunds, mock(PermissionAccess.class), mock(PosApiWebhookService.class));

    @BeforeEach
    void setUp() {
        controller.setAuthorityEpochs(authority);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new AuthUser(9L, "cashier", false, 70L, 7L), null));
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void checkoutAndRefundCannotWriteUnlessOrithosNativeIsTheActiveAuthority() {
        when(authority.requireNativeAuthority(7L, 70L))
                .thenThrow(new BusinessException(40900, "No active native authority"));

        assertThrows(BusinessException.class, () -> controller.checkout("idem-1", new CheckoutRequest()));
        assertThrows(BusinessException.class, () -> controller.refund(17L, "idem-2", new RefundRequest(null, "test", null)));
        verifyNoInteractions(checkout, refunds);
    }
}
