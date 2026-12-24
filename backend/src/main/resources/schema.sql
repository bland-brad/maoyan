CREATE TABLE movie (
    id BIGINT PRIMARY KEY,
    nm VARCHAR(80) NOT NULL,
    intro VARCHAR(200) NOT NULL,
    movie_status INT NOT NULL DEFAULT 1,
    deleted INT NOT NULL DEFAULT 0,
    sort_order INT NOT NULL
);
