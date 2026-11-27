package vn.rikkei.cinemabox.common;

/** Ném ra khi dữ liệu bị trùng hoặc xung đột với trạng thái hiện tại. */
public class ConflictException extends RuntimeException {

    public ConflictException(String message) {
        super(message);
    }
}
