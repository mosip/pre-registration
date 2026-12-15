\c mosip_prereg
-- Upgrade script from 1.4.0 to 1.4.1
-- ------------------------------------------------------------------------------------------
-- otp_hash previously stored hex(userId + splitter + otp), which decodes back to the
-- login identifier and OTP. 1.4.1 stores HMAC-SHA512 of the same input (128 hex chars),
-- keyed with the Pre-Registration client secret. Existing rows cannot be rehashed
-- without the plaintext OTP.
--
-- NOTE: Copy live rows to prereg.otp_transaction_bkp_1_4_0 first, then delete from
-- prereg.otp_transaction. The backup is an operator snapshot only; the application
-- does not read it. Do not drop prereg.otp_transaction — login still uses it.
-- CREATE TABLE IF NOT EXISTS keeps an existing backup if this script is re-run.
-- This hop is one-way; there is no rollback of these rows.
-- An OTP issued just before deploy will not validate; the user requests a new one.
-- ------------------------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS prereg.otp_transaction_bkp_1_4_0 AS
	SELECT * FROM prereg.otp_transaction;

COMMENT ON TABLE prereg.otp_transaction_bkp_1_4_0 IS
	'Archive of prereg.otp_transaction taken before 1.4.0 to 1.4.1 OTP hash change. Operator snapshot only; not used by the application.';

DELETE FROM prereg.otp_transaction;
