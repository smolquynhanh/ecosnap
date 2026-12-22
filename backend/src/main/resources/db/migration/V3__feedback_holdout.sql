-- A validation image is not a training sample or a new submission.
ALTER TABLE scan_feedbacks
    ADD COLUMN holdout_model_version_id INTEGER REFERENCES model_versions(id),
    ADD CONSTRAINT chk_fb_holdout CHECK (
        holdout_model_version_id IS NULL OR
        (review_status = 'approved' AND trained_model_version_id IS NULL)
    );
