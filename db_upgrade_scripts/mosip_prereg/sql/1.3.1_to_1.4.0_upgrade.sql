\c mosip_prereg
-- Upgrade script from 1.3.1 to 1.4.0
-- ------------------------------------------------------------------------------------------
-- 1.4.0 stores SHA-512 of userId + splitter + otp (128 hex chars) via
-- HMACUtils2.sha512DigestAsPlainText. Existing rows cannot be rehashed.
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
	'Archive of prereg.otp_transaction taken before 1.3.1 to 1.4.0 OTP hash change. Operator snapshot only; not used by the application.';

DELETE FROM prereg.otp_transaction;

-- ------------------------------------------------------------------------------------------
-- Move PRID pool from mosip_kernel.kernel.prid to prereg.prid.
-- Copies rows via dblink (same cluster, current session host/user), then drops the source
-- table only. Does not drop mosip_kernel or other kernel tables (commons).
-- If mosip_kernel / kernel.prid is missing (fresh 1.4.0), creates an empty prereg.prid.
-- ------------------------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS prereg.prid(
	prid character varying(36) NOT NULL,
	prid_status character varying(16) NOT NULL,
	cr_by character varying(256) NOT NULL,
	cr_dtimes timestamp NOT NULL,
	upd_by character varying(256),
	upd_dtimes timestamp,
	is_deleted boolean DEFAULT FALSE,
	del_dtimes timestamp,
	CONSTRAINT pk_prid_id PRIMARY KEY (prid)
);

CREATE INDEX IF NOT EXISTS idx_prid_status ON prereg.prid USING btree (prid_status);

COMMENT ON TABLE prereg.prid IS 'PRID: Stores pre-generated PRIDs that are assigned to an individual as part of mosip preregistration process';

GRANT SELECT, INSERT, UPDATE, DELETE, TRUNCATE, REFERENCES ON TABLE prereg.prid TO prereguser;

CREATE EXTENSION IF NOT EXISTS dblink;

DO $$
DECLARE
	src_db boolean;
	src_table boolean;
BEGIN
	SELECT EXISTS(SELECT 1 FROM pg_database WHERE datname = 'mosip_kernel') INTO src_db;
	IF NOT src_db THEN
		RETURN;
	END IF;
	SELECT exists FROM dblink('dbname=mosip_kernel',
		'SELECT to_regclass(''kernel.prid'') IS NOT NULL') AS t(exists boolean) INTO src_table;
	IF NOT src_table THEN
		RETURN;
	END IF;
	INSERT INTO prereg.prid (prid, prid_status, cr_by, cr_dtimes, upd_by, upd_dtimes, is_deleted, del_dtimes)
	SELECT prid, prid_status, cr_by, cr_dtimes, upd_by, upd_dtimes, is_deleted, del_dtimes
	FROM dblink('dbname=mosip_kernel',
		'SELECT prid, prid_status, cr_by, cr_dtimes, upd_by, upd_dtimes, is_deleted, del_dtimes FROM kernel.prid')
	AS t(
		prid character varying(36),
		prid_status character varying(16),
		cr_by character varying(256),
		cr_dtimes timestamp,
		upd_by character varying(256),
		upd_dtimes timestamp,
		is_deleted boolean,
		del_dtimes timestamp)
	ON CONFLICT (prid) DO NOTHING;
	PERFORM dblink_exec('dbname=mosip_kernel', 'DROP TABLE IF EXISTS kernel.prid CASCADE');
END $$;
