package vn.rikkei.cinemabox.common;

/** Ném ra khi request sai (tham số ngoài khoảng, dữ liệu không hợp lệ ngoài Bean Validation). */
public class BadRequestException extends RuntimeException {

    public BadRequestException(String message) {
        super(message);
    }
}
