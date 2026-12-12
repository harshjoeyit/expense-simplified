ALTER TABLE instruments RENAME COLUMN masked_num TO last_four_digits;

UPDATE instruments
SET last_four_digits = SUBSTR(TRIM(last_four_digits), -4)
WHERE last_four_digits IS NOT NULL
  AND LENGTH(TRIM(last_four_digits)) >= 4
  AND TRIM(last_four_digits) NOT GLOB '[0-9][0-9][0-9][0-9]'
  AND SUBSTR(TRIM(last_four_digits), -4) GLOB '[0-9][0-9][0-9][0-9]';
