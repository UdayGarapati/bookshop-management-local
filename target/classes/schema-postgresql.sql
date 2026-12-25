CREATE TABLE IF NOT EXISTS bookshop_Books (
  ID VARCHAR(36) NOT NULL,
  title VARCHAR(255),
  author VARCHAR(255),
  stock INTEGER,
  price DECIMAL(10, 2),
  currency VARCHAR(3) DEFAULT 'EUR',
  baseRating DECIMAL(3, 2) DEFAULT 0,
  baseRatingCount INTEGER DEFAULT 0,
  rating DECIMAL(3, 2) DEFAULT 0,
  ratingCount INTEGER DEFAULT 0,
  PRIMARY KEY(ID)
);

CREATE TABLE IF NOT EXISTS bookshop_Orders (
  ID VARCHAR(36) NOT NULL,
  book_ID VARCHAR(36),
  quantity INTEGER,
  orderDate TIMESTAMP,
  status VARCHAR(20) DEFAULT 'PENDING',
  totalAmount DECIMAL(10, 2),
  currency VARCHAR(3) DEFAULT 'EUR',
  createdBy VARCHAR(80),
  customerName VARCHAR(150),
  deliveryAddress VARCHAR(400),
  deliveryZone VARCHAR(100) DEFAULT 'Standard Delivery',
  paymentTerms VARCHAR(80) DEFAULT 'Immediate Payment',
  customerReference VARCHAR(100),
  invoiceNumber VARCHAR(32),
  deliveryNoteNo VARCHAR(32),
  invoicedAt TIMESTAMP,
  invoiceStatus VARCHAR(20) DEFAULT 'NOT_GENERATED',
  customerRating INTEGER,
  trackingNumber VARCHAR(32),
  trackingStatus VARCHAR(30) DEFAULT 'ORDER_PLACED',
  trackingUpdatedAt TIMESTAMP,
  trackingNote VARCHAR(255),
  PRIMARY KEY(ID)
);

CREATE TABLE IF NOT EXISTS bookshop_SupportRequests (
  ID VARCHAR(36) NOT NULL,
  order_ID VARCHAR(36),
  book_ID VARCHAR(36),
  createdBy VARCHAR(80),
  customerName VARCHAR(150),
  customerEmail VARCHAR(150),
  customerPhone VARCHAR(50),
  customerAddr VARCHAR(400),
  productTitle VARCHAR(255),
  productAuthor VARCHAR(255),
  orderQty INTEGER,
  orderTotal DECIMAL(10, 2),
  orderCurrency VARCHAR(3),
  trackingNumber VARCHAR(32),
  issueType VARCHAR(50),
  subject VARCHAR(150),
  message VARCHAR(1000),
  status VARCHAR(20) DEFAULT 'OPEN',
  staffResponse VARCHAR(1000),
  createdAt TIMESTAMP,
  updatedAt TIMESTAMP,
  PRIMARY KEY(ID)
);

-- Idempotent column additions for pre-existing PostgreSQL databases
ALTER TABLE bookshop_Books ADD COLUMN IF NOT EXISTS baseRating DECIMAL(3, 2) DEFAULT 0;
ALTER TABLE bookshop_Books ADD COLUMN IF NOT EXISTS baseRatingCount INTEGER DEFAULT 0;
ALTER TABLE bookshop_Books ADD COLUMN IF NOT EXISTS rating DECIMAL(3, 2) DEFAULT 0;
ALTER TABLE bookshop_Books ADD COLUMN IF NOT EXISTS ratingCount INTEGER DEFAULT 0;
ALTER TABLE bookshop_Orders ADD COLUMN IF NOT EXISTS customerRating INTEGER;
ALTER TABLE bookshop_Orders ADD COLUMN IF NOT EXISTS trackingNumber VARCHAR(32);
ALTER TABLE bookshop_Orders ADD COLUMN IF NOT EXISTS trackingStatus VARCHAR(30) DEFAULT 'ORDER_PLACED';
ALTER TABLE bookshop_Orders ADD COLUMN IF NOT EXISTS trackingUpdatedAt TIMESTAMP;
ALTER TABLE bookshop_Orders ADD COLUMN IF NOT EXISTS trackingNote VARCHAR(255);

CREATE TABLE IF NOT EXISTS cds_outbox_Messages (
  ID VARCHAR(36) NOT NULL,
  timestamp TIMESTAMP,
  target VARCHAR(255),
  msg TEXT,
  attempts INTEGER DEFAULT 0,
  partition INTEGER DEFAULT 0,
  lastError TEXT,
  lastAttemptTimestamp TIMESTAMP,
  status VARCHAR(23),
  task VARCHAR(255),
  appid VARCHAR(255),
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
  Orders_0.customerRating,
  Orders_0.trackingNumber,
  COALESCE(Orders_0.trackingStatus, CASE WHEN Orders_0.status = 'CANCELLED' THEN 'CANCELLED' ELSE 'ORDER_PLACED' END) AS trackingStatus,
  Orders_0.trackingUpdatedAt,
  Orders_0.trackingNote,
  CASE WHEN COALESCE(Orders_0.trackingStatus, CASE WHEN Orders_0.status = 'CANCELLED' THEN 'CANCELLED' ELSE 'ORDER_PLACED' END) = 'DELIVERED' THEN 3 WHEN COALESCE(Orders_0.trackingStatus, CASE WHEN Orders_0.status = 'CANCELLED' THEN 'CANCELLED' ELSE 'ORDER_PLACED' END) = 'CANCELLED' THEN 1 ELSE 2 END AS trackingCriticality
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
  Orders_0.customerRating,
  Orders_0.trackingNumber,
  COALESCE(Orders_0.trackingStatus, CASE WHEN Orders_0.status = 'CANCELLED' THEN 'CANCELLED' ELSE 'ORDER_PLACED' END) AS trackingStatus,
  Orders_0.trackingUpdatedAt,
  Orders_0.trackingNote,
  CASE WHEN COALESCE(Orders_0.trackingStatus, CASE WHEN Orders_0.status = 'CANCELLED' THEN 'CANCELLED' ELSE 'ORDER_PLACED' END) = 'DELIVERED' THEN 3 WHEN COALESCE(Orders_0.trackingStatus, CASE WHEN Orders_0.status = 'CANCELLED' THEN 'CANCELLED' ELSE 'ORDER_PLACED' END) = 'CANCELLED' THEN 1 ELSE 2 END AS trackingCriticality
FROM bookshop_Orders AS Orders_0;


CREATE OR REPLACE VIEW bookshop_CatalogService_SupportRequests AS SELECT
  SR_0.ID,
  SR_0.order_ID,
  SR_0.book_ID,
  SR_0.createdBy,
  SR_0.customerName,
  SR_0.customerEmail,
  SR_0.customerPhone,
  SR_0.customerAddr,
  SR_0.productTitle,
  SR_0.productAuthor,
  SR_0.orderQty,
  SR_0.orderTotal,
  SR_0.orderCurrency,
  SR_0.trackingNumber,
  SR_0.issueType,
  SR_0.subject,
  SR_0.message,
  SR_0.status,
  SR_0.staffResponse,
  SR_0.createdAt,
  SR_0.updatedAt,
  CASE WHEN SR_0.status = 'RESOLVED' THEN 3 WHEN SR_0.status = 'IN_PROGRESS' THEN 2 ELSE 1 END AS statusCriticality
FROM bookshop_SupportRequests AS SR_0;

CREATE OR REPLACE VIEW bookshop_CustomerService_SupportRequests AS SELECT
  SR_0.ID,
  SR_0.order_ID,
  SR_0.book_ID,
  SR_0.createdBy,
  SR_0.customerName,
  SR_0.customerEmail,
  SR_0.customerPhone,
  SR_0.customerAddr,
  SR_0.productTitle,
  SR_0.productAuthor,
  SR_0.orderQty,
  SR_0.orderTotal,
  SR_0.orderCurrency,
  SR_0.trackingNumber,
  SR_0.issueType,
  SR_0.subject,
  SR_0.message,
  SR_0.status,
  SR_0.staffResponse,
  SR_0.createdAt,
  SR_0.updatedAt,
  CASE WHEN SR_0.status = 'RESOLVED' THEN 3 WHEN SR_0.status = 'IN_PROGRESS' THEN 2 ELSE 1 END AS statusCriticality
FROM bookshop_SupportRequests AS SR_0;
