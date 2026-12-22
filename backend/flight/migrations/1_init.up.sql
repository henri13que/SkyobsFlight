CREATE TABLE subscriptions (
 user_id text NOT NULL, leg text NOT NULL, query_data text NOT NULL, departure bigint NOT NULL, expires bigint NOT NULL,
 snapshot text, next_check bigint NOT NULL DEFAULT 0, PRIMARY KEY(user_id,leg)
);
CREATE INDEX subscriptions_due ON subscriptions(next_check);
CREATE TABLE usage_limits (bucket text PRIMARY KEY, hits integer NOT NULL, expires bigint NOT NULL);
