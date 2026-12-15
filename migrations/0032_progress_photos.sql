-- Progress photos (#287): metadata in D1, the image bytes in the private R2 bucket
-- PROGRESS_PHOTOS under progress-photos/<user_id>/<photo_id>. Nothing here is public.
CREATE TABLE progress_photos (
  id TEXT PRIMARY KEY,
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  taken_on TEXT NOT NULL,
  pose TEXT NOT NULL,
  content_type TEXT NOT NULL,
  bytes INTEGER NOT NULL,
  object_key TEXT NOT NULL UNIQUE,
  notes TEXT,
  created_at TEXT NOT NULL
);
CREATE INDEX idx_progress_photos_user_pose_date ON progress_photos (user_id, pose, taken_on);
