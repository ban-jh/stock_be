package org.shaloman.pj.marketdata.dto;

import jakarta.validation.constraints.NotEmpty;
import org.shaloman.pj.marketdata.domain.CollectionTarget;

import java.util.Set;

/** 수집 시작 요청. 예: {"targets":["STOCKS","INDICES","CANDLES"]} */
public record StartCollectionRequest(@NotEmpty Set<CollectionTarget> targets) {}
