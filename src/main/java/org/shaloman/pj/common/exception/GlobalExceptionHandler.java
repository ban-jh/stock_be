package org.shaloman.pj.common.exception;
import org.shaloman.pj.common.api.ApiResponse;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.*;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.shaloman.pj.market.toss.exception.TossApiException;

/**
 * 입력/중복/미존재/예상하지 못한 예외를 공통 API 형식으로 응답합니다.
 * 예상하지 못한 예외(500)는 원인을 찾을 수 있도록 서버 로그에 스택과 함께 남깁니다(응답에는 내부 내용을 넣지 않음).
 */
@RestControllerAdvice
public class GlobalExceptionHandler {
 private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(GlobalExceptionHandler.class);
 /** 요청 본문이 JSON으로 읽히지 않을 때(형식 오류, 잘못된 날짜 등): 500이 아니라 400. */
 @ExceptionHandler(org.springframework.http.converter.HttpMessageNotReadableException.class)
 public ResponseEntity<ApiResponse<Void>> unreadable(org.springframework.http.converter.HttpMessageNotReadableException e){
  log.warn("요청 본문을 읽을 수 없음: {}", e.getMostSpecificCause().getMessage());
  return ResponseEntity.badRequest().body(ApiResponse.failure("INVALID_REQUEST","요청 본문 형식이 올바르지 않습니다."));
 }
 @ExceptionHandler(MethodArgumentNotValidException.class)
 public ResponseEntity<ApiResponse<Void>> invalid(MethodArgumentNotValidException e){
  String m=e.getBindingResult().getFieldErrors().stream().findFirst().map(x->x.getField()+": "+x.getDefaultMessage()).orElse("요청값이 올바르지 않습니다.");
  return ResponseEntity.badRequest().body(ApiResponse.failure("INVALID_REQUEST",m));
 }
 @ExceptionHandler(IllegalArgumentException.class)
 public ResponseEntity<ApiResponse<Void>> badRequest(IllegalArgumentException e){return ResponseEntity.badRequest().body(ApiResponse.failure("INVALID_ARGUMENT",e.getMessage()));}
 @ExceptionHandler(DuplicateKeyException.class)
 public ResponseEntity<ApiResponse<Void>> duplicate(DuplicateKeyException e){return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiResponse.failure("DUPLICATE_RESOURCE","같은 식별자의 데이터가 이미 존재합니다."));}
 @ExceptionHandler(ConflictException.class)
 public ResponseEntity<ApiResponse<Void>> conflict(ConflictException e){return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiResponse.failure("CONFLICT",e.getMessage()));}
 @ExceptionHandler(ResourceNotFoundException.class)
 public ResponseEntity<ApiResponse<Void>> missing(ResourceNotFoundException e){return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ApiResponse.failure("NOT_FOUND",e.getMessage()));}
 /** 없는 경로 요청. 처리하지 않으면 아래 Exception 처리로 넘어가 500이 됩니다. */
 @ExceptionHandler(org.springframework.web.servlet.resource.NoResourceFoundException.class)
 public ResponseEntity<ApiResponse<Void>> noRoute(org.springframework.web.servlet.resource.NoResourceFoundException e){return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ApiResponse.failure("NOT_FOUND","요청한 경로가 없습니다."));}
 @ExceptionHandler(TossApiException.class)
 public ResponseEntity<ApiResponse<Void>> tossFailure(TossApiException e){
  HttpStatus status=TossApiException.NOT_CONFIGURED.equals(e.getErrorCode())?HttpStatus.SERVICE_UNAVAILABLE
   :e.getHttpStatus()==429?HttpStatus.TOO_MANY_REQUESTS:HttpStatus.BAD_GATEWAY;
  ResponseEntity.BodyBuilder response=ResponseEntity.status(status);
  if(e.getHttpStatus()==429 && e.getRetryAfter()!=null && !e.getRetryAfter().isBlank()) response.header(HttpHeaders.RETRY_AFTER,e.getRetryAfter());
  return response.body(ApiResponse.failure(e.getErrorCode(),e.getMessage()));
 }
 /** 그 밖의 모든 예외. 로그에 원인을 남기고 일반 오류 문구만 응답합니다. */
 @ExceptionHandler(Exception.class)
 public ResponseEntity<ApiResponse<Void>> unexpected(Exception e){log.error("처리하지 못한 예외", e); return ResponseEntity.internalServerError().body(ApiResponse.failure("INTERNAL_ERROR","요청 처리 중 오류가 발생했습니다."));}
}
