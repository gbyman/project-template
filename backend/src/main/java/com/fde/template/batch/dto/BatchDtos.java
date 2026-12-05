package com.fde.template.batch.dto;

import java.util.List;

import com.fde.template.batch.BatchParam;

/** 배치 관리 DTO */
public final class BatchDtos {

    private BatchDtos() {
    }

    /** 실행 가능한 배치 (ManualBatchJob). jobName 은 Spring Batch Job 이름 (이력의 배치 이름) */
    public record BatchJobInfo(
            String name,
            String label,
            String description,
            String jobName,
            List<BatchParam> parameters,
            boolean running) {
    }
}
