package com.project.template.common.file;

/** 첨부파일 생명주기 상태 */
public enum AttachmentStatus {
    /** 업로드 직후 아직 업무 엔티티에 연결되지 않은 임시 상태 (일정 시간 후 스케줄러가 정리) */
    TEMP,
    /** 업무 엔티티 저장 시 확정된 상태 */
    CONFIRMED,
    /** 정리 대상으로 확정되어 저장소 삭제를 기다리는 상태 */
    DELETE_PENDING
}
