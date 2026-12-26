-- Up to three categories per word (not only the most frequent), so the price page can offer real alternatives:
-- "мляко" is mostly yogurt in the day's names, but fresh milk must be one tap away.
DROP TABLE shopping.generic_word;
CREATE TABLE shopping.generic_word (
    word     text NOT NULL,
    category int NOT NULL,
    hits     int NOT NULL,
    PRIMARY KEY (word, category)
);
CREATE INDEX generic_word_prefix ON shopping.generic_word (word text_pattern_ops);
