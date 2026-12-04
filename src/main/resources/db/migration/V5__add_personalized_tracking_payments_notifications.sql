-- ==============================================================================
-- Flyway Migration: V4__add_personalized_tracking_payments_notifications.sql
-- Description: Adds personalized flight tracking status to user_trips,
--              Stripe payment transactions table, and multi-channel metadata
--              to notifications_queue.
-- ==============================================================================

-- 1. Extend user_trips with personalized tracking fields
ALTER TABLE user_trips
    ADD COLUMN IF NOT EXISTS personalized_tracking BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS tracking_status VARCHAR(30) NOT NULL DEFAULT 'INACTIVE',
    ADD COLUMN IF NOT EXISTS tracking_activated_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN IF NOT EXISTS notify_email VARCHAR(150),
    ADD COLUMN IF NOT EXISTS notify_phone VARCHAR(20);

-- 2. Create payments table for Stripe Checkout (live & simulated)
CREATE TABLE IF NOT EXISTS payments (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    trip_id UUID NOT NULL REFERENCES user_trips(id) ON DELETE CASCADE,
    provider VARCHAR(30) NOT NULL DEFAULT 'STRIPE',
    mode VARCHAR(20) NOT NULL DEFAULT 'SIMULATED',
    stripe_session_id VARCHAR(255),
    stripe_payment_intent_id VARCHAR(255),
    checkout_url TEXT,
    amount NUMERIC(10, 2) NOT NULL DEFAULT 5.00,
    currency VARCHAR(10) NOT NULL DEFAULT 'USD',
    status VARCHAR(30) NOT NULL DEFAULT 'PENDING',
    description VARCHAR(255),
    paid_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_payments_user ON payments(user_id);
CREATE INDEX IF NOT EXISTS idx_payments_trip ON payments(trip_id);
CREATE INDEX IF NOT EXISTS idx_payments_stripe_session ON payments(stripe_session_id);

-- 3. Extend notifications_queue with channel, recipients, subject, read flag, and created_at
ALTER TABLE notifications_queue
    ADD COLUMN IF NOT EXISTS channel VARCHAR(20) NOT NULL DEFAULT 'EMAIL',
    ADD COLUMN IF NOT EXISTS recipient_email VARCHAR(150),
    ADD COLUMN IF NOT EXISTS recipient_phone VARCHAR(20),
    ADD COLUMN IF NOT EXISTS subject VARCHAR(200),
    ADD COLUMN IF NOT EXISTS is_read BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW();

CREATE INDEX IF NOT EXISTS idx_notifications_queue_user_read ON notifications_queue(user_id, is_read);
