-- ==========================================================
-- STEP 0: Create schema
-- ==========================================================
-- req_loc / created_loc are PostGIS points, so the extension must be present.
-- If this fails, install PostGIS (Stack Builder on Windows) before running the script.
CREATE EXTENSION IF NOT EXISTS postgis;

CREATE SCHEMA IF NOT EXISTS virginia_dev_saayam_rdbms;
SET search_path TO virginia_dev_saayam_rdbms, public;  -- public holds the PostGIS types

-- ==========================================================
-- STEP 0b: One-time migration to the renamed tables
--
-- Runs only while the legacy singular-named tables are still present.
-- Once they have been dropped, the guard is false forever after, so
-- repeat runs of this script are no-ops and never drop or reseed.
-- req_add_info is dropped too so it is recreated with its foreign key
-- pointing at the new "requests" table.
-- ==========================================================
DO '
BEGIN
    IF EXISTS (
        SELECT 1 FROM information_schema.tables
        WHERE table_schema = ''virginia_dev_saayam_rdbms''
          AND table_name = ''request''
    ) THEN
        DROP TABLE IF EXISTS virginia_dev_saayam_rdbms.req_add_info CASCADE;
        DROP TABLE IF EXISTS virginia_dev_saayam_rdbms.request CASCADE;
        DROP TABLE IF EXISTS virginia_dev_saayam_rdbms.users CASCADE;
        DROP TABLE IF EXISTS virginia_dev_saayam_rdbms.request_status CASCADE;
        DROP TABLE IF EXISTS virginia_dev_saayam_rdbms.request_priority CASCADE;
        DROP TABLE IF EXISTS virginia_dev_saayam_rdbms.request_type CASCADE;
    END IF;
END;
' LANGUAGE plpgsql;

-- ==========================================================
-- STEP 0c: One-time migration to the deployed enum numbering
--
-- The lookup tables used to be seeded as 0=UNSPECIFIED, 1=CREATED, ... which does
-- not match the deployed database (0=CREATED, 1=MATCHING_VOLUNTEER, ...). Those ids
-- are foreign keys, so rows seeded under the old numbering now mean something else.
-- When the legacy UNSPECIFIED row is still present, drop the seeded tables so the
-- rest of this script and data.sql recreate them with the deployed numbering.
-- Once migrated the guard is false forever, so repeat runs change nothing.
-- ==========================================================
DO '
DECLARE
    legacy boolean := false;
BEGIN
    -- the table is read through EXECUTE so it is only planned once we know it exists
    IF EXISTS (
        SELECT 1 FROM information_schema.tables
        WHERE table_schema = ''virginia_dev_saayam_rdbms'' AND table_name = ''request_statuses''
    ) THEN
        EXECUTE ''SELECT EXISTS (SELECT 1 FROM virginia_dev_saayam_rdbms.request_statuses
                                 WHERE req_status_id = 0 AND req_status = ''''UNSPECIFIED'''')''
        INTO legacy;
    END IF;

    IF legacy THEN
        DROP TABLE IF EXISTS virginia_dev_saayam_rdbms.req_add_info CASCADE;
        DROP TABLE IF EXISTS virginia_dev_saayam_rdbms.requests CASCADE;
        DROP TABLE IF EXISTS virginia_dev_saayam_rdbms.request_statuses CASCADE;
        DROP TABLE IF EXISTS virginia_dev_saayam_rdbms.request_priorities CASCADE;
        DROP TABLE IF EXISTS virginia_dev_saayam_rdbms.request_types CASCADE;
        DROP TABLE IF EXISTS virginia_dev_saayam_rdbms.request_for CASCADE;
    END IF;
END;
' LANGUAGE plpgsql;

-- ==========================================================
-- STEP 0d: req_loc became a PostGIS point
--
-- Older local databases have req_loc as VARCHAR holding addresses, which cannot be
-- cast to geometry. Replace the column when it is still text; no-op afterwards.
-- ==========================================================
DO '
BEGIN
    IF EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = ''virginia_dev_saayam_rdbms'' AND table_name = ''requests''
          AND column_name = ''req_loc'' AND data_type = ''character varying''
    ) THEN
        ALTER TABLE virginia_dev_saayam_rdbms.requests DROP COLUMN req_loc;
        ALTER TABLE virginia_dev_saayam_rdbms.requests ADD COLUMN req_loc geometry(Point,4326);
    END IF;
END;
' LANGUAGE plpgsql;

-- ==========================================================
-- STEP 1: Sequences
-- ==========================================================
CREATE SEQUENCE IF NOT EXISTS virginia_dev_saayam_rdbms.user_id_seq START 1 INCREMENT 1;
CREATE SEQUENCE IF NOT EXISTS virginia_dev_saayam_rdbms.request_id_seq START 1 INCREMENT 1;

-- ==========================================================
-- STEP 2: Reference Tables
-- ==========================================================
CREATE TABLE IF NOT EXISTS country (
    country_id SERIAL PRIMARY KEY,
    country_name VARCHAR(255) NOT NULL,
    phone_country_code INT NOT NULL,
    last_update_date TIMESTAMP
);

CREATE TABLE IF NOT EXISTS state (
    state_id SERIAL PRIMARY KEY,
    country_id INT NOT NULL,
    state_name VARCHAR(255) NOT NULL,
    last_update_date TIMESTAMP,
    UNIQUE (country_id, state_id),
    FOREIGN KEY (country_id) REFERENCES country (country_id)
);

CREATE TABLE IF NOT EXISTS user_status (
    user_status_id SERIAL PRIMARY KEY,
    user_status VARCHAR(255) NOT NULL,
    user_status_desc VARCHAR(255),
    last_update_date TIMESTAMP
);

CREATE TABLE IF NOT EXISTS user_category (
    user_category_id SERIAL PRIMARY KEY,
    user_category VARCHAR(255) NOT NULL,
    user_category_desc VARCHAR(255),
    last_update_date TIMESTAMP
);

-- ==========================================================
-- STEP 3: Users Table + Function + Trigger
-- ==========================================================
CREATE TABLE IF NOT EXISTS users (
    user_id VARCHAR(255) PRIMARY KEY,
    state_id INT NULL,
    country_id INT NULL,
    user_status_id INT NULL,
    user_category_id INT NULL,
    full_name VARCHAR(255),
    first_name VARCHAR(255),
    middle_name VARCHAR(255),
    last_name VARCHAR(255),
    primary_email_address VARCHAR(255),
    primary_phone_number VARCHAR(255),
    addr_ln1 VARCHAR(255),
    addr_ln2 VARCHAR(255),
    addr_ln3 VARCHAR(255),
    city_name VARCHAR(255),
    zip_code VARCHAR(255),
    last_location POINT,
    last_update_date TIMESTAMP,
    time_zone VARCHAR(255),
    profile_picture_path VARCHAR(255),
    gender VARCHAR(255),
    language_1 VARCHAR(255),
    language_2 VARCHAR(255),
    language_3 VARCHAR(255),
    promotion_wizard_stage INT,
    promotion_wizard_last_update_date TIMESTAMP,
    FOREIGN KEY (country_id) REFERENCES country (country_id),
    FOREIGN KEY (state_id) REFERENCES state (state_id),
    FOREIGN KEY (user_status_id) REFERENCES user_status (user_status_id),
    FOREIGN KEY (user_category_id) REFERENCES user_category (user_category_id)
);

CREATE OR REPLACE FUNCTION virginia_dev_saayam_rdbms.generate_sid()
RETURNS TRIGGER AS '
DECLARE
    seq_id INT;
    new_id VARCHAR(20);
BEGIN
    -- Only generate an id when the caller did not supply one, so seed data
    -- can insert explicit user ids.
    IF NEW.user_id IS NULL THEN
        seq_id := nextval(''virginia_dev_saayam_rdbms.user_id_seq'');
        new_id := ''SID-00-'' || LPAD(FLOOR(seq_id / 1000000)::TEXT, 3, ''0'') || ''-'' ||
                  LPAD(FLOOR((seq_id % 1000000) / 1000)::TEXT, 3, ''0'') || ''-'' ||
                  LPAD((seq_id % 1000)::TEXT, 3, ''0'');
        NEW.user_id := new_id;
    END IF;
    RETURN NEW;
END;
' LANGUAGE plpgsql;

DO '
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_trigger WHERE tgname = ''before_insert_users''
    ) THEN
        CREATE TRIGGER before_insert_users
        BEFORE INSERT ON users
        FOR EACH ROW
        EXECUTE FUNCTION generate_sid();
    END IF;
END;
' LANGUAGE plpgsql;

-- ==========================================================
-- STEP 4: Request Reference Tables
-- ==========================================================
CREATE TABLE IF NOT EXISTS request_statuses (
    req_status_id SERIAL PRIMARY KEY,
    req_status VARCHAR(255) NOT NULL,
    req_status_desc VARCHAR(255),
    last_updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS request_priorities (
    req_priority_id SERIAL PRIMARY KEY,
    req_priority VARCHAR(255) NOT NULL,
    req_priority_desc VARCHAR(255),
    last_updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS request_types (
    req_type_id SERIAL PRIMARY KEY,
    req_type VARCHAR(255) NOT NULL,
    req_type_desc VARCHAR(255),
    last_updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS request_category (
    request_category_id SERIAL PRIMARY KEY,
    request_category VARCHAR(255) NOT NULL,
    request_category_desc VARCHAR(255),
    last_updated_date TIMESTAMP
);

CREATE TABLE IF NOT EXISTS help_categories (
    cat_id VARCHAR(50) PRIMARY KEY,
    cat_name VARCHAR(100) NOT NULL,
    cat_desc VARCHAR(150) NOT NULL
);

CREATE TABLE IF NOT EXISTS help_categories_map (
    child_id VARCHAR(50) PRIMARY KEY,
    parent_id VARCHAR(50),
    FOREIGN KEY (parent_id) REFERENCES help_categories (cat_id),
    FOREIGN KEY (child_id) REFERENCES help_categories (cat_id)
);

CREATE TABLE IF NOT EXISTS request_isleadvol (
    req_islead_id SERIAL PRIMARY KEY,
    req_islead VARCHAR(15) NOT NULL,
    req_islead_desc VARCHAR(100),
    last_updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS request_for (
    req_for_id SERIAL PRIMARY KEY,
    req_for VARCHAR(255) NOT NULL,
    req_for_desc VARCHAR(255),
    last_updated_at TIMESTAMP
);

-- ==========================================================
-- STEP 4b: Align reference-table timestamp column with the entities
--
-- These tables originally used last_updated_date; the entities (and the dev
-- database) use last_updated_at. Rename in place when the old column is still
-- present, so existing local databases pick up the change without being dropped.
-- Newly created tables already have the new name, making this a no-op.
-- ==========================================================
DO '
DECLARE
    t text;
BEGIN
    FOREACH t IN ARRAY ARRAY[''request_statuses'', ''request_priorities'', ''request_types'',
                             ''request_isleadvol'', ''request_for'']
    LOOP
        IF EXISTS (
            SELECT 1 FROM information_schema.columns
            WHERE table_schema = ''virginia_dev_saayam_rdbms''
              AND table_name = t
              AND column_name = ''last_updated_date''
        ) THEN
            EXECUTE format(''ALTER TABLE virginia_dev_saayam_rdbms.%I RENAME COLUMN last_updated_date TO last_updated_at'', t);
        END IF;
    END LOOP;

    -- the requests table used last_update_date (singular "update")
    IF EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = ''virginia_dev_saayam_rdbms''
          AND table_name = ''requests''
          AND column_name = ''last_update_date''
    ) THEN
        ALTER TABLE virginia_dev_saayam_rdbms.requests RENAME COLUMN last_update_date TO last_updated_at;
    END IF;
END;
' LANGUAGE plpgsql;

-- ==========================================================
-- STEP 5: Additional Info Metadata Tables
-- ==========================================================
CREATE TABLE IF NOT EXISTS req_add_info_metadata (
    field_id VARCHAR(70) PRIMARY KEY,
    field_name_key VARCHAR(255),
    field_type VARCHAR(50),
    status VARCHAR(50),
    cat_id VARCHAR(50)
);

CREATE TABLE IF NOT EXISTS list_item_metadata (
    item_id VARCHAR(100) PRIMARY KEY,
    field_id VARCHAR(70),
    item_value VARCHAR(255),
    item_type VARCHAR(50),
    FOREIGN KEY (field_id) REFERENCES req_add_info_metadata (field_id)
);

-- ==========================================================
-- STEP 6: Request Table + Sequence Function + Trigger
-- ==========================================================
CREATE TABLE IF NOT EXISTS requests (
    req_id VARCHAR(255) PRIMARY KEY,
    creator_id VARCHAR(255) NOT NULL,
    req_for_id INT NOT NULL,
    req_cat_id VARCHAR(50) NOT NULL,
    req_islead_id INT NOT NULL,
    req_type_id INT NOT NULL,
    req_priority_id INT NOT NULL,
    req_status_id INT NOT NULL,
    req_loc geometry(Point,4326),
    created_loc geometry(Point,4326),
    req_subj VARCHAR(125) NOT NULL,
    req_desc VARCHAR(255) NOT NULL,
    req_doc_link TEXT,
    audio_req_desc VARCHAR(255),
    iscalamity BOOLEAN,
    submission_date TIMESTAMP,
    serviced_date TIMESTAMP,
    last_updated_at TIMESTAMP,
    deletion_reason VARCHAR(255),
    beneficiary_id VARCHAR(255),
    lead_volunteer_id VARCHAR(255),
    to_public BOOLEAN,
    FOREIGN KEY (creator_id) REFERENCES users (user_id),
    FOREIGN KEY (req_status_id) REFERENCES request_statuses (req_status_id),
    FOREIGN KEY (req_priority_id) REFERENCES request_priorities (req_priority_id),
    FOREIGN KEY (req_type_id) REFERENCES request_types (req_type_id),
    FOREIGN KEY (req_cat_id) REFERENCES help_categories (cat_id),
    FOREIGN KEY (req_for_id) REFERENCES request_for (req_for_id),
    FOREIGN KEY (req_islead_id) REFERENCES request_isleadvol (req_islead_id)
);

ALTER TABLE virginia_dev_saayam_rdbms.requests ADD COLUMN IF NOT EXISTS iscalamity BOOLEAN;
ALTER TABLE virginia_dev_saayam_rdbms.requests ADD COLUMN IF NOT EXISTS req_doc_link TEXT;
ALTER TABLE virginia_dev_saayam_rdbms.requests ADD COLUMN IF NOT EXISTS deletion_reason VARCHAR(255);
ALTER TABLE virginia_dev_saayam_rdbms.requests ADD COLUMN IF NOT EXISTS created_loc geometry(Point,4326);
ALTER TABLE virginia_dev_saayam_rdbms.requests ADD COLUMN IF NOT EXISTS beneficiary_id VARCHAR(255);
ALTER TABLE virginia_dev_saayam_rdbms.requests ADD COLUMN IF NOT EXISTS lead_volunteer_id VARCHAR(255);
ALTER TABLE virginia_dev_saayam_rdbms.requests ADD COLUMN IF NOT EXISTS to_public BOOLEAN;

CREATE OR REPLACE FUNCTION virginia_dev_saayam_rdbms.generate_request_id()
RETURNS TRIGGER AS '
DECLARE
    seq_id INT;
    new_id VARCHAR(30);
BEGIN
    -- Only generate an id when the caller did not supply one, so seed data
    -- can insert explicit request ids.
    IF NEW.req_id IS NULL THEN
        seq_id := nextval(''virginia_dev_saayam_rdbms.request_id_seq'');
        new_id := ''REQ-'' || LPAD(FLOOR(seq_id / 100000000)::TEXT, 2, ''0'') || ''-'' ||
                  LPAD(FLOOR((seq_id % 100000000) / 100000)::TEXT, 3, ''0'') || ''-'' ||
                  LPAD(FLOOR((seq_id % 100000) / 1000)::TEXT, 3, ''0'') || ''-'' ||
                  LPAD((seq_id % 1000)::TEXT, 4, ''0'');
        NEW.req_id := new_id;
    END IF;
    RETURN NEW;
END;
' LANGUAGE plpgsql;

DO '
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_trigger WHERE tgname = ''before_insert_requests''
    ) THEN
        CREATE TRIGGER before_insert_requests
        BEFORE INSERT ON requests
        FOR EACH ROW
        EXECUTE FUNCTION generate_request_id();
    END IF;
END;
' LANGUAGE plpgsql;

-- ==========================================================
-- STEP 7: Request Additional Info Join Table
-- ==========================================================
CREATE TABLE IF NOT EXISTS req_add_info (
    info_id SERIAL PRIMARY KEY,
    req_id VARCHAR(255) NOT NULL,
    field_id VARCHAR(70) NOT NULL,
    item_id VARCHAR(100) NULL,
    field_value VARCHAR(255) NULL,
    UNIQUE (req_id, field_id, item_id),
    FOREIGN KEY (req_id) REFERENCES requests(req_id),
    FOREIGN KEY (field_id) REFERENCES req_add_info_metadata(field_id),
    FOREIGN KEY (item_id) REFERENCES list_item_metadata(item_id)
);
-- ==========================================================
-- STEP 5: sentiment analysis support (issue #105)
-- Mirrors virginia_dev_saayam_rdbms on dev: a lookup table of the four
-- sentiment classifications, and a parallel "bad request" table that flagged
-- requests are written to instead of `requests`.
-- ==========================================================

CREATE TABLE IF NOT EXISTS sentiment_codes (
    code       INT PRIMARY KEY,              -- 0, 1, 2, 3
    code_label VARCHAR(50)  NOT NULL,        -- short human-readable name
    code_desc  VARCHAR(255) NOT NULL,        -- what this code means
    last_updated_at TIMESTAMP WITHOUT TIME ZONE DEFAULT (now() AT TIME ZONE 'UTC')
);

-- Flagged requests get their own id space: BREQ-xxx-xxx-xxx-xxxx
CREATE SEQUENCE IF NOT EXISTS fraud_request_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

CREATE TABLE IF NOT EXISTS fraud_requests (
    req_id          VARCHAR(255) PRIMARY KEY,
    req_user_id     VARCHAR(255) NOT NULL,
    req_for_id      INT          NOT NULL,
    req_islead_id   INT          NOT NULL,
    req_cat_id      VARCHAR(50)  NOT NULL,
    req_type_id     INT          NOT NULL,
    req_priority_id INT          NOT NULL,
    req_status_id   INT          NOT NULL,
    req_loc         geometry(Point,4326),
    iscalamity      BOOLEAN,
    req_subj        VARCHAR(125) NOT NULL,
    req_desc        VARCHAR(255) NOT NULL,
    req_doc_link    TEXT,
    audio_req_desc  VARCHAR(255),
    submission_date TIMESTAMP,
    serviced_date   TIMESTAMP,
    to_public       BOOLEAN DEFAULT FALSE,
    ref_code        INT          NOT NULL,
    last_updated_at TIMESTAMP WITHOUT TIME ZONE DEFAULT (now() AT TIME ZONE 'UTC'),
    created_loc     geometry(Point,4326),
    beneficiary_id  VARCHAR(255),
    is_emergency_alerted      BOOLEAN DEFAULT FALSE,
    emergency_alert_timestamp TIMESTAMP,
    CONSTRAINT fraud_requests_ref_code_fkey        FOREIGN KEY (ref_code)        REFERENCES sentiment_codes(code),
    CONSTRAINT fraud_requests_req_user_id_fkey     FOREIGN KEY (req_user_id)     REFERENCES users(user_id),
    CONSTRAINT fk_fraud_requests_beneficiary       FOREIGN KEY (beneficiary_id)  REFERENCES users(user_id),
    CONSTRAINT fraud_requests_req_cat_id_fkey      FOREIGN KEY (req_cat_id)      REFERENCES help_categories(cat_id),
    CONSTRAINT fraud_requests_req_for_id_fkey      FOREIGN KEY (req_for_id)      REFERENCES request_for(req_for_id),
    CONSTRAINT fraud_requests_req_islead_id_fkey   FOREIGN KEY (req_islead_id)   REFERENCES request_isleadvol(req_islead_id),
    CONSTRAINT fraud_requests_req_priority_id_fkey FOREIGN KEY (req_priority_id) REFERENCES request_priorities(req_priority_id),
    CONSTRAINT fraud_requests_req_status_id_fkey   FOREIGN KEY (req_status_id)   REFERENCES request_statuses(req_status_id),
    CONSTRAINT fraud_requests_req_type_id_fkey     FOREIGN KEY (req_type_id)     REFERENCES request_types(req_type_id)
);

-- req_id is generated by the database, exactly as it is for `requests`, so the
-- JPA entity can rely on @GeneratedValue rather than building ids in Java.
CREATE OR REPLACE FUNCTION generate_fraud_req_id() RETURNS trigger AS '
DECLARE
    seq_id BIGINT;
    padded TEXT;
BEGIN
    seq_id := nextval(''virginia_dev_saayam_rdbms.fraud_request_id_seq'');
    padded := LPAD(seq_id::TEXT, 13, ''0'');
    NEW.req_id := ''BREQ-'' || SUBSTRING(padded FROM 1 FOR 3) || ''-'' || SUBSTRING(padded FROM 4 FOR 3) || ''-'' || SUBSTRING(padded FROM 7 FOR 3) || ''-'' || SUBSTRING(padded FROM 10 FOR 4);
    RETURN NEW;
END;
' LANGUAGE plpgsql;

CREATE OR REPLACE FUNCTION set_updated_at() RETURNS trigger AS '
BEGIN
    NEW.last_updated_at = NOW();
    RETURN NEW;
END;
' LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS before_insert_fraud_requests ON fraud_requests;
CREATE TRIGGER before_insert_fraud_requests
BEFORE INSERT ON fraud_requests
FOR EACH ROW
EXECUTE FUNCTION generate_fraud_req_id();

DROP TRIGGER IF EXISTS trg_fraud_requests_updated_at ON fraud_requests;
CREATE TRIGGER trg_fraud_requests_updated_at
BEFORE UPDATE ON fraud_requests
FOR EACH ROW
EXECUTE FUNCTION set_updated_at();
