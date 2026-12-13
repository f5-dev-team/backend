ALTER TABLE scholarship_documents
    DROP CHECK ck_06_01,
    ADD CONSTRAINT ck_06_10 CHECK (
        file_type IN ('PDF', 'HWP', 'HWPX', 'JPEG', 'PNG', 'DOC', 'DOCX', 'XLSX', 'PPTX', 'ZIP')
    );
