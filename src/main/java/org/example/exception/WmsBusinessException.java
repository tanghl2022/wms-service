package org.example.exception;

/**
 * WMS业务异常。
 *
 * 例如：
 * 库存不存在、
 * 可用库存不足、
 * 幂等Key冲突等。
 */
public class WmsBusinessException extends RuntimeException {

    public WmsBusinessException(String message) {
        super(message);
    }
}