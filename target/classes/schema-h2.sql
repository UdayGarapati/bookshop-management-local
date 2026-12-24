CREATE TABLE IF NOT EXISTS bookshop_Books (
  ID NVARCHAR(36) NOT NULL,
  title NVARCHAR(255),
  author NVARCHAR(255),
  stock INTEGER,
  price DECIMAL(10, 2),
  currency NVARCHAR(3) DEFAULT 'EUR',
  baseRating DECIMAL(3, 2) DEFAULT 0,
  baseRatingCount INTEGER DEFAULT 0,
  rating DECIMAL(3, 2) DEFAULT 0,
  ratingCount INTEGER DEFAULT 0,
  PRIMARY KEY(ID)
);

CREATE TABLE IF NOT EXISTS bookshop_Orders (
  ID NVARCHAR(36) NOT NULL,
  book_ID NVARCHAR(36),
  quantity INTEGER,
  orderDate TIMESTAMP(0),
  status NVARCHAR(20) DEFAULT 'PENDING',
  totalAmount DECIMAL(10, 2),
  currency NVARCHAR(3) DEFAULT 'EUR',
  createdBy NVARCHAR(80),
  customerName NVARCHAR(150),
  deliveryAddress NVARCHAR(400),
  deliveryZone NVARCHAR(100) DEFAULT 'Standard Delivery',
  paymentTerms NVARCHAR(80) DEFAULT 'Immediate Payment',
  customerReference NVARCHAR(100),
  invoiceNumber NVARCHAR(32),
  deliveryNoteNo NVARCHAR(32),
  invoicedAt TIMESTAMP(0),
  invoiceStatus NVARCHAR(20) DEFAULT 'NOT_GENERATED',
  customerRating INTEGER,
  PRIMARY KEY(ID)
);

CREATE TABLE IF NOT EXISTS cds_outbox_Messages (
  ID NVARCHAR(36) NOT NULL,
  timestamp TIMESTAMP(7),
  target NVARCHAR(255),
  msg NCLOB,
  attempts INTEGER DEFAULT 0,
  "PARTITION" INTEGER DEFAULT 0,
  lastError NCLOB,
  lastAttemptTimestamp TIMESTAMP(7),
  status NVARCHAR(23),
  task NVARCHAR(255),
  appid NVARCHAR(255),
  PRIMARY KEY(ID)
);

CREATE OR REPLACE VIEW bookshop_CatalogService_Books AS SELECT
  Books_0.ID,
  Books_0.title,
  Books_0.author,
  Books_0.stock,
  Books_0.price,
  Books_0.currency,
  CASE WHEN Books_0.stock = 0 THEN 1 WHEN Books_0.stock < 10 THEN 2 ELSE 3 END AS criticality,
  CASE WHEN Books_0.stock = 0 THEN 'Out of Stock' WHEN Books_0.stock < 10 THEN 'Low Stock' ELSE 'In Stock' END AS stockStatus,
  COALESCE(Books_0.baseRating, 0) AS baseRating,
  COALESCE(Books_0.baseRatingCount, 0) AS baseRatingCount,
  COALESCE(Books_0.rating, 0) AS rating,
  COALESCE(Books_0.ratingCount, 0) AS ratingCount
FROM bookshop_Books AS Books_0;

CREATE OR REPLACE VIEW bookshop_CatalogService_Orders AS SELECT
  Orders_0.ID,
  Orders_0.book_ID,
  Orders_0.quantity,
  Orders_0.orderDate,
  Orders_0.status,
  Orders_0.totalAmount,
  Orders_0.currency,
  Orders_0.createdBy,
  Orders_0.customerName,
  Orders_0.deliveryAddress,
  Orders_0.deliveryZone,
  Orders_0.paymentTerms,
  Orders_0.customerReference,
  Orders_0.invoiceNumber,
  Orders_0.deliveryNoteNo,
  Orders_0.invoicedAt,
  Orders_0.invoiceStatus,
  CASE WHEN Orders_0.status = 'CONFIRMED' THEN 3 WHEN Orders_0.status = 'CANCELLED' THEN 1 ELSE 2 END AS statusCriticality,
  CASE WHEN Orders_0.invoiceStatus = 'ISSUED' THEN 3 WHEN Orders_0.invoiceStatus = 'VOIDED' THEN 1 ELSE 2 END AS invoiceCriticality,
  Orders_0.customerRating
FROM bookshop_Orders AS Orders_0;

CREATE OR REPLACE VIEW bookshop_CustomerService_Books AS SELECT
  Books_0.ID,
  Books_0.title,
  Books_0.author,
  Books_0.stock,
  Books_0.price,
  Books_0.currency,
  CASE WHEN Books_0.stock = 0 THEN 1 WHEN Books_0.stock < 10 THEN 2 ELSE 3 END AS criticality,
  CASE WHEN Books_0.stock = 0 THEN 'Out of Stock' WHEN Books_0.stock < 10 THEN 'Low Stock' ELSE 'In Stock' END AS stockStatus,
  COALESCE(Books_0.baseRating, 0) AS baseRating,
  COALESCE(Books_0.baseRatingCount, 0) AS baseRatingCount,
  COALESCE(Books_0.rating, 0) AS rating,
  COALESCE(Books_0.ratingCount, 0) AS ratingCount
FROM bookshop_Books AS Books_0;

CREATE OR REPLACE VIEW bookshop_CustomerService_Orders AS SELECT
  Orders_0.ID,
  Orders_0.book_ID,
  Orders_0.quantity,
  Orders_0.orderDate,
  Orders_0.status,
  Orders_0.totalAmount,
  Orders_0.currency,
  Orders_0.createdBy,
  Orders_0.customerName,
  Orders_0.deliveryAddress,
  Orders_0.deliveryZone,
  Orders_0.paymentTerms,
  Orders_0.customerReference,
  Orders_0.invoiceNumber,
  Orders_0.deliveryNoteNo,
  Orders_0.invoicedAt,
  Orders_0.invoiceStatus,
  CASE WHEN Orders_0.status = 'CONFIRMED' THEN 3 WHEN Orders_0.status = 'CANCELLED' THEN 1 ELSE 2 END AS statusCriticality,
  CASE WHEN Orders_0.invoiceStatus = 'ISSUED' THEN 3 WHEN Orders_0.invoiceStatus = 'VOIDED' THEN 1 ELSE 2 END AS invoiceCriticality,
  Orders_0.customerRating
FROM bookshop_Orders AS Orders_0;
