-- History, personal bests, progression and the exercise in-use check filter session_exercises
-- by exercise_id. Plan, template and program exercise tables already index that column.
CREATE INDEX idx_session_exercises_exercise ON session_exercises (exercise_id);
