-- "Iron Basics 5×5" already names its scheme; 0040's frequency suffix made it "Iron Basics 5×5 3×".
-- The card shows "3× pro Woche" anyway, so this one title goes back to the plain name.
UPDATE programs SET title = 'Iron Basics 5×5'
WHERE id = 'iron-basics-5x5-3' AND user_id IS NULL;

UPDATE program_translations SET title = 'Iron Basics 5×5'
WHERE program_id = 'iron-basics-5x5-3';
