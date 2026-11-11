package io.github.harshjoeyit.export.model;

import lombok.Builder;

import java.time.LocalDate;

@Builder
public record CsvExportInput(
        Long statementId,
        LocalDate periodStartDate,
        LocalDate periodEndDate
){}
