package com.ife.simulator.domain;

public record SourceLocation(
        String file,
        String classOrModule,
        String methodOrFunction,
        String lineRange
) {
}
