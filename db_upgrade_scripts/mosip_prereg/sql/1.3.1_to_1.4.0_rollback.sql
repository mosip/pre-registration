\c mosip_prereg
-- OTP hash hop is one-way. PRID statuses are copied back onto the kept kernel.prid table.
\echo 'prereg.otp_transaction is not restored from prereg.otp_transaction_bkp_1_4_0.'
\echo 'Upgrade archived live rows then deleted them because otp_hash format changed; existing rows cannot be reused after the hop.'
\echo 'Putting those rows back would re-expose login identifiers and OTPs in the live table.'
\echo '1.4.0 otp_hash is SHA-512; old hex rows cannot be validated after the hop, and new SHA-512 rows cannot be validated on 1.3.1.'
\echo 'OTP rows are short-lived login challenges. Users request a new OTP. The archive table is an operator snapshot only.'

-- ------------------------------------------------------------------------------------------
-- Copy current PRID statuses onto mosip_kernel.kernel.prid (table was not dropped on
-- upgrade), then drop prereg.prid. Requires mosip_kernel from commons.
-- ACCESS EXCLUSIVE on prereg.prid blocks pridgenerator for this statement (including retries).
-- ON CONFLICT DO UPDATE overwrites a stale remote row left by a failed earlier attempt.
-- ------------------------------------------------------------------------------------------
CREATE EXTENSION IF NOT EXISTS dblink;

DO $$
DECLARE
	src_db boolean;
	r record;
BEGIN
	IF to_regclass('prereg.prid') IS NULL THEN
		RETURN;
	END IF;
	SELECT EXISTS(SELECT 1 FROM pg_database WHERE datname = 'mosip_kernel') INTO src_db;
	IF NOT src_db THEN
		RAISE EXCEPTION 'mosip_kernel does not exist; cannot restore kernel.prid';
	END IF;
	LOCK TABLE prereg.prid IN ACCESS EXCLUSIVE MODE;
	PERFORM dblink_exec('dbname=mosip_kernel',
		'CREATE TABLE IF NOT EXISTS kernel.prid(
			prid character varying(36) NOT NULL,
			prid_status character varying(16) NOT NULL,
			cr_by character varying(256) NOT NULL,
			cr_dtimes timestamp NOT NULL,
			upd_by character varying(256),
			upd_dtimes timestamp,
			is_deleted boolean DEFAULT FALSE,
			del_dtimes timestamp,
			CONSTRAINT pk_prid_id PRIMARY KEY (prid)
		)');
	PERFORM dblink_exec('dbname=mosip_kernel',
		'CREATE INDEX IF NOT EXISTS idx_prid_status ON kernel.prid USING btree (prid_status)');
	FOR r IN SELECT prid, prid_status, cr_by, cr_dtimes, upd_by, upd_dtimes, is_deleted, del_dtimes FROM prereg.prid
	LOOP
		PERFORM dblink_exec('dbname=mosip_kernel',
			format('INSERT INTO kernel.prid (prid, prid_status, cr_by, cr_dtimes, upd_by, upd_dtimes, is_deleted, del_dtimes) VALUES (%L, %L, %L, %L, %L, %L, %L, %L) ON CONFLICT (prid) DO UPDATE SET prid_status = EXCLUDED.prid_status, cr_by = EXCLUDED.cr_by, cr_dtimes = EXCLUDED.cr_dtimes, upd_by = EXCLUDED.upd_by, upd_dtimes = EXCLUDED.upd_dtimes, is_deleted = EXCLUDED.is_deleted, del_dtimes = EXCLUDED.del_dtimes',
				r.prid, r.prid_status, r.cr_by, r.cr_dtimes, r.upd_by, r.upd_dtimes, r.is_deleted, r.del_dtimes));
	END LOOP;
	PERFORM dblink_exec('dbname=mosip_kernel',
		'GRANT SELECT, INSERT, UPDATE, DELETE, TRUNCATE, REFERENCES ON TABLE kernel.prid TO kerneluser');
	DROP TABLE prereg.prid;
END $$;
