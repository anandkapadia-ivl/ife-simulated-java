package com.ife.simulator.scenarios.pools;

/** Thrown when a caller cannot borrow a connection before its timeout expires. */
public class IfePoolStarvationException extends RuntimeException {

    public IfePoolStarvationException(String message) {
        super(message);
    }
}
