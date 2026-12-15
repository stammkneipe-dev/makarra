/**
 * Real export layouts, one row per set, as the apps write them.
 *
 * Hevy (workouts.csv):
 * title,start_time,end_time,description,exercise_title,superset_id,exercise_notes,set_index,
 * set_type,weight_kg,reps,distance_km,duration_seconds,rpe
 *
 * Strong (strong.csv):
 * Date,Workout Name,Duration,Exercise Name,Set Order,Weight,Reps,Distance,Seconds,Notes,
 * Workout Notes,RPE
 *
 * FitNotes (fitnotes.csv):
 * Date,Exercise,Category,Weight (kg),Weight (lbs),Reps,Distance (km),Distance (mi),Time,Notes
 */
export const HEVY_CSV = [
  "title,start_time,end_time,description,exercise_title,superset_id,exercise_notes,set_index,set_type,weight_kg,reps,distance_km,duration_seconds,rpe",
  "Push Day,2024-01-15 18:30:00,2024-01-15 19:45:00,,Barbell Squat,,,0,warmup,40,10,,,",
  'Push Day,2024-01-15 18:30:00,2024-01-15 19:45:00,,"Barbell Squat",,,"1",normal,80,5,,,',
  "Push Day,2024-01-15 18:30:00,2024-01-15 19:45:00,,Plank,,,2,normal,0,1,,60,",
  "Push Day,2024-01-15 18:30:00,2024-01-15 19:45:00,,Unicorn Press,,,3,normal,20,8,,,",
  "Pull Day,2024-01-17 07:00:00,2024-01-17 08:00:00,,Bent Over Barbell Row,,,0,normal,50,8,,,",
  "Pull Day,2024-01-17 07:00:00,2024-01-17 08:00:00,,Bent Over Barbell Row,,,1,normal,50,8,,,",
  "Pull Day,2024-01-17 07:00:00,2024-01-17 08:00:00,,Running,,,2,normal,,,5,1800,",
  "Broken Day,not-a-date,not-a-date,,Barbell Squat,,,0,normal,,,,,",
].join("\n");

export const STRONG_CSV = [
  "Date,Workout Name,Duration,Exercise Name,Set Order,Weight,Reps,Distance,Seconds,Notes,Workout Notes,RPE",
  "2024-02-01 09:00:00,Leg Day,1h 10m,Barbell Squat,1,80,5,,,,Heavy day,",
  "2024-02-01 09:00:00,Leg Day,1h 10m,Barbell Squat,2,82.5,5,,,,,",
  "2024-02-01 09:00:00,Leg Day,1h 10m,Plank,1,,1,,60,,",
  "2024-02-03 10:00:00,Push Day,45m,Bench Press (Barbell),1,60,8,,,,Chest,",
].join("\n");

export const FITNOTES_CSV = [
  "Date,Exercise,Category,Weight (kg),Weight (lbs),Reps,Distance (km),Distance (mi),Time,Notes",
  "2024-03-01,Barbell Squat,Legs,60,,10,,,,,",
  "2024-03-01,Barbell Squat,Legs,60,,10,,,,,",
  "2024-03-01,Plank,Core,,,,,,01:30,",
  "2024-03-01,Deadlift,Dumbbells (Total),,100,5,,,,,",
].join("\n");

/** Quoted fields with a comma, a line break, and an escaped quote, in CRLF with a BOM. */
export const QUOTED_CSV =
  '\uFEFFtitle,start_time,exercise_title,set_index,reps\r\n"Squat, heavy",2024-01-15 18:30:00,"Bench ""Max"" Press",0,5\r\n';

/** A header Makarra does not know. */
export const UNKNOWN_CSV = "day,move,load\n2024-01-15,Squat,80\n";

/** An opening quote that never closes. */
export const UNTERMINATED_CSV =
  'title,start_time,exercise_title,set_index\n"Push Day,2024-01-15 18:30:00,Squat,0\n';
