package io.mosip.preregistration.core.common.service;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.dao.DataIntegrityViolationException;

import io.mosip.preregistration.core.common.entity.UserDetails;
import io.mosip.preregistration.core.common.repository.UserDetailsRepository;

public class UserDetailsTxHelperTest {

    @Mock
    private UserDetailsRepository userDetailsRepository;

    @InjectMocks
    private UserDetailsTxHelper userDetailsTxHelper;

    public UserDetailsTxHelperTest() {
        MockitoAnnotations.openMocks(this);
    }

    @Test
    public void testSaveInNewTransactionReturnsPersistedRow() {
        UserDetails userDetails = new UserDetails();
        userDetails.setUserId(UUID.randomUUID());
        when(userDetailsRepository.save(userDetails)).thenReturn(userDetails);

        assertSame(userDetails, userDetailsTxHelper.saveInNewTransaction(userDetails));
        verify(userDetailsRepository).save(userDetails);
    }

    /** The violation must reach the caller, which re-reads the winner's row outside this transaction. */
    @Test
    public void testSaveInNewTransactionPropagatesDuplicateKeyViolation() {
        UserDetails userDetails = new UserDetails();
        when(userDetailsRepository.save(userDetails))
                .thenThrow(new DataIntegrityViolationException("duplicate key value violates unique constraint"));

        assertThrows(DataIntegrityViolationException.class,
                () -> userDetailsTxHelper.saveInNewTransaction(userDetails));
    }

}
