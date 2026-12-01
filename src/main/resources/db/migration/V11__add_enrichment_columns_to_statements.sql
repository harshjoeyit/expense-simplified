ALTER TABLE statements ADD COLUMN enrichment_status TEXT NOT NULL DEFAULT 'NOT_STARTED';
ALTER TABLE statements ADD COLUMN enrichment_error TEXT;
