CREATE TABLE IF NOT EXISTS trip_approval_dispatch (
    approval_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (approval_id)
) ENGINE=InnoDB;
