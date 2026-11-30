-- Quién revisó la lista por última vez: el portal o GitHub (las de IP o puerto propio, que Cloudflare no deja abrir).
ALTER TABLE listas ADD COLUMN revisada_por TEXT NOT NULL DEFAULT 'portal';
