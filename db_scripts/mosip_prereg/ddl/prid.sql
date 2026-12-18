-- PRID pool for pridgenerator-service. Moved from mosip_kernel.kernel.prid in 1.4.0.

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
COMMENT ON COLUMN prereg.prid.prid IS 'PRID: Pre-generated PRIDs (Pre registration IDs), which will be used to assign to an individual';
COMMENT ON COLUMN prereg.prid.prid_status IS 'PRID Status: Status of the pre-generated PRID, whether it is available or assigned.';
COMMENT ON COLUMN prereg.prid.cr_by IS 'Created By : ID or name of the user who create / insert record';
COMMENT ON COLUMN prereg.prid.cr_dtimes IS 'Created DateTimestamp : Date and Timestamp when the record is created/inserted';
COMMENT ON COLUMN prereg.prid.upd_by IS 'Updated By : ID or name of the user who update the record with new values';
COMMENT ON COLUMN prereg.prid.upd_dtimes IS 'Updated DateTimestamp : Date and Timestamp when any of the fields in the record is updated with new values.';
COMMENT ON COLUMN prereg.prid.is_deleted IS 'IS_Deleted : Flag to mark whether the record is Soft deleted.';
COMMENT ON COLUMN prereg.prid.del_dtimes IS 'Deleted DateTimestamp : Date and Timestamp when the record is soft deleted with is_deleted=TRUE';
