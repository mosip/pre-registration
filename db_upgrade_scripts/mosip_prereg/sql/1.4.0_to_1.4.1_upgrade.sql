\c mosip_prereg
-- Upgrade script from 1.4.0 to 1.4.1
-- ------------------------------------------------------------------------------------------
-- otp_hash previously stored hex(userId + splitter + otp), which decodes back to the
-- login identifier and OTP. 1.4.1 stores SHA-256 of the same input (64 hex chars).
-- Existing rows cannot be rehashed without the plaintext OTP; they are short-lived OTP
-- records, so delete them. An OTP issued just before deploy will not validate; the user
-- requests a new one.
-- ------------------------------------------------------------------------------------------
DELETE FROM prereg.otp_transaction;
