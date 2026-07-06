CREATE TABLE users (
    id                            UUID PRIMARY KEY,
    email                         VARCHAR(255) NOT NULL UNIQUE,
    password_hash                 VARCHAR(100),
    name                          VARCHAR(100) NOT NULL,
    roles                         VARCHAR(255) NOT NULL DEFAULT 'USER',
    email_verified                BOOLEAN      NOT NULL DEFAULT FALSE,
    provider                      VARCHAR(20)  NOT NULL DEFAULT 'LOCAL',
    verification_token            VARCHAR(64),
    verification_token_expires_at TIMESTAMPTZ,
    reset_token                   VARCHAR(64),
    reset_token_expires_at        TIMESTAMPTZ,
    created_at                    TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX idx_users_verification_token ON users (verification_token) WHERE verification_token IS NOT NULL;
CREATE INDEX idx_users_reset_token ON users (reset_token) WHERE reset_token IS NOT NULL;
