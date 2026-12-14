\c mosip_prereg
-- Rollback script from 1.4.1 to 1.4.0
-- ------------------------------------------------------------------------------------------
-- otp_transaction rows deleted on upgrade cannot be restored (plaintext OTP is gone).
-- Rolling the application back to hex otp_hash only affects newly generated OTPs.
-- ------------------------------------------------------------------------------------------
\echo 'Rollback Queries not required for transition from $CURRENT_VERSION to $UPGRADE_VERSION'
