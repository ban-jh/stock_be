package org.shaloman.pj.system.roadmap;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.shaloman.pj.common.exception.ResourceNotFoundException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * 로드맵 문서를 요청마다 다시 읽습니다. 문서가 진행 상황의 유일한 원본이며, 화면은 읽기만 합니다.
 * 기본 경로는 stock_be 디렉터리에서 서버를 실행한다는 전제의 상대 경로입니다.
 */
@Service
public class RoadmapService {
    private final Path path;

    public RoadmapService(@Value("${stock.docs.roadmap-path:docs/03-roadmap.md}") String path) {
        this.path = Path.of(path);
    }

    public Roadmap read() {
        if (!Files.isRegularFile(path)) {
            throw new ResourceNotFoundException("로드맵 문서를 찾을 수 없습니다. stock.docs.roadmap-path 설정을 확인하세요.");
        }
        try {
            return RoadmapParser.parse(Files.readString(path, StandardCharsets.UTF_8),
                    Files.getLastModifiedTime(path).toInstant());
        } catch (IOException e) {
            throw new IllegalStateException("로드맵 문서를 읽지 못했습니다.", e);
        }
    }
}
