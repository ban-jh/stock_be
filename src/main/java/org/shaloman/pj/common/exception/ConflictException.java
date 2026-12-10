package org.shaloman.pj.common.exception;

/** 현재 상태와 충돌하는 요청(예: 이미 실행 중인 작업을 다시 시작). 409로 응답합니다. */
public class ConflictException extends RuntimeException {
    public ConflictException(String message) {
        super(message);
    }
}
