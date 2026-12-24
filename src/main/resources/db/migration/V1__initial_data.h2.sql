-- Initial data for H2 development database
-- This runs automatically when using the development profile

INSERT INTO BOOKSHOP_BOOKS (ID, TITLE, AUTHOR, STOCK, PRICE, CURRENCY, BASERATING, BASERATINGCOUNT, RATING, RATINGCOUNT) VALUES
('0193f7d8-7c2a-4f8b-9d1e-3a5b7c9e2f4a', 'The Great Gatsby', 'F. Scott Fitzgerald', 25, 12.99, 'EUR', 4.40, 1, 4.40, 1),
('0193f7d8-7c2a-4f8b-9d1e-3a5b7c9e2f4b', 'To Kill a Mockingbird', 'Harper Lee', 30, 14.99, 'EUR', 4.70, 1, 4.70, 1),
('0193f7d8-7c2a-4f8b-9d1e-3a5b7c9e2f4c', '1984', 'George Orwell', 20, 13.99, 'EUR', 4.50, 1, 4.50, 1),
('0193f7d8-7c2a-4f8b-9d1e-3a5b7c9e2f4d', 'Pride and Prejudice', 'Jane Austen', 15, 11.99, 'EUR', 4.60, 1, 4.60, 1),
('0193f7d8-7c2a-4f8b-9d1e-3a5b7c9e2f4e', 'The Catcher in the Rye', 'J.D. Salinger', 18, 12.50, 'EUR', 4.00, 1, 4.00, 1),
('0193f7d8-7c2a-4f8b-9d1e-3a5b7c9e2f4f', 'Lord of the Flies', 'William Golding', 22, 13.50, 'EUR', 4.10, 1, 4.10, 1),
('0193f7d8-7c2a-4f8b-9d1e-3a5b7c9e2f50', 'Animal Farm', 'George Orwell', 35, 9.99, 'EUR', 4.50, 1, 4.50, 1),
('0193f7d8-7c2a-4f8b-9d1e-3a5b7c9e2f51', 'Brave New World', 'Aldous Huxley', 12, 14.50, 'EUR', 4.30, 1, 4.30, 1),
('0193f7d8-7c2a-4f8b-9d1e-3a5b7c9e2f52', 'The Hobbit', 'J.R.R. Tolkien', 28, 15.99, 'EUR', 4.80, 1, 4.80, 1),
('0193f7d8-7c2a-4f8b-9d1e-3a5b7c9e2f53', 'Fahrenheit 451', 'Ray Bradbury', 17, 12.99, 'EUR', 4.20, 1, 4.20, 1);
