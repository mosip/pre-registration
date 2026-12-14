\c mosip_prereg
-- Rollback script from 1.4.1 to 1.4.0
-- ------------------------------------------------------------------------------------------
-- otp_hash is SHA-256 on 1.4.1 and reversible hex on 1.4.0. Rows written by either
-- build cannot be validated by the other. Upgrade and rollback both delete
-- prereg.otp_transaction so in-flight OTPs cannot block login after the version
-- change. Users request a new OTP.
-- ------------------------------------------------------------------------------------------
DELETE FROM prereg.otp_transaction;
