CREATE TABLE orders (
    id                    BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
    origin_latitude       DECIMAL(9, 6) NOT NULL,
    origin_longitude      DECIMAL(9, 6) NOT NULL,
    destination_latitude  DECIMAL(9, 6) NOT NULL,
    destination_longitude DECIMAL(9, 6) NOT NULL,
    distance              INT           NOT NULL COMMENT 'meters',
    status                VARCHAR(10)   NOT NULL DEFAULT 'UNASSIGNED'
);
