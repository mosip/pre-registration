\c mosip_prereg
-- Upgrade script from 1.3.0 to 1.3.1
-- ------------------------------------------------------------------------------------------
-- Introduces canonical user registry table (prereg.user_details) for PII security.
-- Eliminates plaintext PII replication across cr_by/upd_by/cr_appuser_id fields by
-- storing a hash->UUID surrogate mapping with encrypted original for audit/notifications.
--
-- NOTE: This is a ONE-WAY migration. Once ownership columns are rewritten to surrogate UUIDs,
-- prereg.user_details holds the only reverse mapping back to the raw identifier. See
-- 1.3.0_to_1.3.1_rollback.sql for the constraints on rolling this back safely.
-- ------------------------------------------------------------------------------------------

CREATE TABLE IF NOT EXISTS prereg.user_details (
    user_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    identifier_hash VARCHAR(128) NOT NULL UNIQUE,
    identifier_encrypted TEXT NOT NULL,
    cr_dtimes TIMESTAMP NOT NULL,
    encrypted_dtimes TIMESTAMP NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_user_details_cr_dtimes
  ON prereg.user_details (cr_dtimes);

CREATE INDEX IF NOT EXISTS idx_user_details_encrypted_dtimes
  ON prereg.user_details (encrypted_dtimes);

GRANT SELECT, INSERT, UPDATE, DELETE, REFERENCES ON prereg.user_details TO prereguser;

-- ------------------------------------------------------------------------------------------
-- OTP hash (issue #1176): otp_hash previously stored hex(userId + splitter + otp), which
-- decodes back to the login identifier and OTP. 1.3.1 stores HMAC-SHA512 of the same input
-- (128 hex chars), keyed with the Pre-Registration client secret. Existing rows cannot be
-- rehashed without the plaintext OTP.
--
-- NOTE: Copy live rows to prereg.otp_transaction_bkp_1_3_0 first, then delete from
-- prereg.otp_transaction. The backup is an operator snapshot only; the application
-- does not read it. Do not drop prereg.otp_transaction — login still uses it.
-- CREATE TABLE IF NOT EXISTS keeps an existing backup if this script is re-run.
-- This hop is one-way; there is no rollback of these rows.
-- An OTP issued just before deploy will not validate; the user requests a new one.
-- ------------------------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS prereg.otp_transaction_bkp_1_3_0 AS
	SELECT * FROM prereg.otp_transaction;

COMMENT ON TABLE prereg.otp_transaction_bkp_1_3_0 IS
	'Archive of prereg.otp_transaction taken before 1.3.0 to 1.3.1 OTP hash change. Operator snapshot only; not used by the application.';

DELETE FROM prereg.otp_transaction;
