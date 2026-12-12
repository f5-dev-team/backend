ALTER TABLE scholarship_conditions
    DROP CHECK ck_05_04,
    ADD CONSTRAINT ck_05_05 CHECK (field_name IN (
        'department', 'grade', 'enrollmentStatus', 'cumulativeGpa', 'previousSemesterGpa',
        'incomeBracket', 'volunteerHours', 'age', 'residenceAddress', 'gender', 'nationalityType', 'other'
    ));
