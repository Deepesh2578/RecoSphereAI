-- Demo seed data for local development.
--
-- This is NOT MovieLens data and is not an evaluation benchmark. It exists only
-- so the catalog API has deterministic records to browse.
--
-- The seed lives in a separate Flyway location (db/seed) and is excluded from
-- tests and non-demo environments by setting:
--   FLYWAY_LOCATIONS=classpath:db/migration
--
-- Fixed UUIDs make the repeatable migration idempotent.

INSERT INTO categories (id, slug, name, description) VALUES
    ('10000000-0000-4000-8000-000000000001', 'movies', 'Movies', 'Feature films and shorts'),
    ('10000000-0000-4000-8000-000000000002', 'series', 'Series', 'Episodic and serialized shows'),
    ('10000000-0000-4000-8000-000000000003', 'documentaries', 'Documentaries', 'Non-fiction storytelling'),
    ('10000000-0000-4000-8000-000000000004', 'books', 'Books', 'Fiction and non-fiction reading'),
    ('10000000-0000-4000-8000-000000000005', 'games', 'Games', 'Interactive entertainment'),
    ('10000000-0000-4000-8000-000000000006', 'audio', 'Audio', 'Music, shows, and spoken word')
ON CONFLICT (slug) DO NOTHING;

INSERT INTO catalog_items
    (id, title, description, category_id, release_year, active) VALUES
    ('20000000-0000-4000-8000-000000000001',
     'The Cartographer''s Orbit',
     'A surveyor maps a station that keeps rearranging itself.',
     '10000000-0000-4000-8000-000000000001', 2021, true),
    ('20000000-0000-4000-8000-000000000002',
     'Signal at Low Tide',
     'A coastal radio operator hears a transmission from next week.',
     '10000000-0000-4000-8000-000000000001', 2019, true),
    ('20000000-0000-4000-8000-000000000003',
     'Quiet Machines',
     'A slow-burn series about the people who maintain forgotten systems.',
     '10000000-0000-4000-8000-000000000002', 2023, true),
    ('20000000-0000-4000-8000-000000000004',
     'Nine Winters in Oslo',
     'A drama series following a family across a decade of winters.',
     '10000000-0000-4000-8000-000000000002', 2020, true),
    ('20000000-0000-4000-8000-000000000005',
     'The Last Analog Cinema',
     'A documentary about projectionists preserving film in a digital age.',
     '10000000-0000-4000-8000-000000000003', 2018, true),
    ('20000000-0000-4000-8000-000000000006',
     'Mapping the Deep',
     'Scientists chart the least explored parts of the ocean.',
     '10000000-0000-4000-8000-000000000003', 2022, true),
    ('20000000-0000-4000-8000-000000000007',
     'The Salt Archive',
     'A novel about memory, libraries, and a city built on salt.',
     '10000000-0000-4000-8000-000000000004', 2017, true),
    ('20000000-0000-4000-8000-000000000008',
     'Small Systems',
     'An illustrated guide to everyday algorithms and decision making.',
     '10000000-0000-4000-8000-000000000004', 2024, true),
    ('20000000-0000-4000-8000-000000000009',
     'Lantern Harbor',
     'A cooperative puzzle game about restoring a lighthouse town.',
     '10000000-0000-4000-8000-000000000005', 2023, true),
    ('20000000-0000-4000-8000-000000000010',
     'Midnight Frequency',
     'An album of late-night electronic instrumentals.',
     '10000000-0000-4000-8000-000000000006', 2022, true)
ON CONFLICT (id) DO NOTHING;

INSERT INTO catalog_item_tags (catalog_item_id, tag) VALUES
    ('20000000-0000-4000-8000-000000000001', 'science-fiction'),
    ('20000000-0000-4000-8000-000000000001', 'mystery'),
    ('20000000-0000-4000-8000-000000000002', 'mystery'),
    ('20000000-0000-4000-8000-000000000002', 'drama'),
    ('20000000-0000-4000-8000-000000000003', 'science-fiction'),
    ('20000000-0000-4000-8000-000000000003', 'drama'),
    ('20000000-0000-4000-8000-000000000004', 'drama'),
    ('20000000-0000-4000-8000-000000000005', 'film'),
    ('20000000-0000-4000-8000-000000000006', 'science'),
    ('20000000-0000-4000-8000-000000000007', 'fantasy'),
    ('20000000-0000-4000-8000-000000000007', 'literary'),
    ('20000000-0000-4000-8000-000000000008', 'non-fiction'),
    ('20000000-0000-4000-8000-000000000009', 'puzzle'),
    ('20000000-0000-4000-8000-000000000009', 'cooperative'),
    ('20000000-0000-4000-8000-000000000010', 'electronic')
ON CONFLICT (catalog_item_id, tag) DO NOTHING;
