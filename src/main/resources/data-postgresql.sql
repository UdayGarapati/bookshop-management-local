-- Initial seed data for PostgreSQL (idempotent across restarts)
INSERT INTO bookshop_Books (ID, title, author, stock, price, currency, baseRating, baseRatingCount, rating, ratingCount) VALUES
('0193f7d8-7c2a-4f8b-9d1e-3a5b7c9e2f4a', 'The Great Gatsby', 'F. Scott Fitzgerald', 25, 12.99, 'EUR', 4.40, 1, 4.40, 1),
('0193f7d8-7c2a-4f8b-9d1e-3a5b7c9e2f4b', 'To Kill a Mockingbird', 'Harper Lee', 30, 14.99, 'EUR', 4.70, 1, 4.70, 1),
('0193f7d8-7c2a-4f8b-9d1e-3a5b7c9e2f4c', '1984', 'George Orwell', 20, 13.99, 'EUR', 4.50, 1, 4.50, 1),
('0193f7d8-7c2a-4f8b-9d1e-3a5b7c9e2f4d', 'Pride and Prejudice', 'Jane Austen', 15, 11.99, 'EUR', 4.60, 1, 4.60, 1),
('0193f7d8-7c2a-4f8b-9d1e-3a5b7c9e2f4e', 'The Catcher in the Rye', 'J.D. Salinger', 18, 12.50, 'EUR', 4.00, 1, 4.00, 1),
('0193f7d8-7c2a-4f8b-9d1e-3a5b7c9e2f4f', 'Lord of the Flies', 'William Golding', 22, 13.50, 'EUR', 4.10, 1, 4.10, 1),
('0193f7d8-7c2a-4f8b-9d1e-3a5b7c9e2f50', 'Animal Farm', 'George Orwell', 35, 9.99, 'EUR', 4.50, 1, 4.50, 1),
('0193f7d8-7c2a-4f8b-9d1e-3a5b7c9e2f51', 'Brave New World', 'Aldous Huxley', 12, 14.50, 'EUR', 4.30, 1, 4.30, 1),
('0193f7d8-7c2a-4f8b-9d1e-3a5b7c9e2f52', 'The Hobbit', 'J.R.R. Tolkien', 28, 15.99, 'EUR', 4.80, 1, 4.80, 1),
('0193f7d8-7c2a-4f8b-9d1e-3a5b7c9e2f53', 'Fahrenheit 451', 'Ray Bradbury', 17, 12.99, 'EUR', 4.20, 1, 4.20, 1)
ON CONFLICT (ID) DO NOTHING;

-- Backfill baseline ratings once for existing rows added before rating columns existed
UPDATE bookshop_Books SET baseRating = 4.40, baseRatingCount = 1, rating = 4.40, ratingCount = 1 WHERE ID = '0193f7d8-7c2a-4f8b-9d1e-3a5b7c9e2f4a' AND COALESCE(baseRatingCount, 0) = 0;
UPDATE bookshop_Books SET baseRating = 4.70, baseRatingCount = 1, rating = 4.70, ratingCount = 1 WHERE ID = '0193f7d8-7c2a-4f8b-9d1e-3a5b7c9e2f4b' AND COALESCE(baseRatingCount, 0) = 0;
UPDATE bookshop_Books SET baseRating = 4.50, baseRatingCount = 1, rating = 4.50, ratingCount = 1 WHERE ID = '0193f7d8-7c2a-4f8b-9d1e-3a5b7c9e2f4c' AND COALESCE(baseRatingCount, 0) = 0;
UPDATE bookshop_Books SET baseRating = 4.60, baseRatingCount = 1, rating = 4.60, ratingCount = 1 WHERE ID = '0193f7d8-7c2a-4f8b-9d1e-3a5b7c9e2f4d' AND COALESCE(baseRatingCount, 0) = 0;
UPDATE bookshop_Books SET baseRating = 4.00, baseRatingCount = 1, rating = 4.00, ratingCount = 1 WHERE ID = '0193f7d8-7c2a-4f8b-9d1e-3a5b7c9e2f4e' AND COALESCE(baseRatingCount, 0) = 0;
UPDATE bookshop_Books SET baseRating = 4.10, baseRatingCount = 1, rating = 4.10, ratingCount = 1 WHERE ID = '0193f7d8-7c2a-4f8b-9d1e-3a5b7c9e2f4f' AND COALESCE(baseRatingCount, 0) = 0;
UPDATE bookshop_Books SET baseRating = 4.50, baseRatingCount = 1, rating = 4.50, ratingCount = 1 WHERE ID = '0193f7d8-7c2a-4f8b-9d1e-3a5b7c9e2f50' AND COALESCE(baseRatingCount, 0) = 0;
UPDATE bookshop_Books SET baseRating = 4.30, baseRatingCount = 1, rating = 4.30, ratingCount = 1 WHERE ID = '0193f7d8-7c2a-4f8b-9d1e-3a5b7c9e2f51' AND COALESCE(baseRatingCount, 0) = 0;
UPDATE bookshop_Books SET baseRating = 4.80, baseRatingCount = 1, rating = 4.80, ratingCount = 1 WHERE ID = '0193f7d8-7c2a-4f8b-9d1e-3a5b7c9e2f52' AND COALESCE(baseRatingCount, 0) = 0;
UPDATE bookshop_Books SET baseRating = 4.20, baseRatingCount = 1, rating = 4.20, ratingCount = 1 WHERE ID = '0193f7d8-7c2a-4f8b-9d1e-3a5b7c9e2f53' AND COALESCE(baseRatingCount, 0) = 0;

-- Backfill tracking metadata once for pre-existing orders
UPDATE bookshop_Orders
SET trackingNumber = 'TRK-' || UPPER(SUBSTRING(REPLACE(ID, '-', '') FROM 1 FOR 8)),
    trackingStatus = CASE WHEN status = 'CANCELLED' THEN 'CANCELLED' ELSE 'ORDER_PLACED' END,
    trackingUpdatedAt = COALESCE(orderDate, CURRENT_TIMESTAMP),
    trackingNote = CASE WHEN status = 'CANCELLED' THEN 'Order cancelled and stock restored.' ELSE 'Order confirmed and awaiting packing.' END
WHERE trackingNumber IS NULL OR trackingNumber = '';
