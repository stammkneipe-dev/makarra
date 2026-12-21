-- Physical limitations (issue #438): joints or body areas a user marked as affected.
-- JSON array of LimitedJoint ids (src/domain/joints.ts); an unknown id reads as none.
ALTER TABLE profiles ADD COLUMN limited_joints TEXT NOT NULL DEFAULT '[]';
