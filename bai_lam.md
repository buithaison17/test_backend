# Bài làm CinemaBox – Database + Backend

Họ tên:
Mã sinh viên:
Lớp:

## Pha 1 (không dùng AI)

Tự đánh dấu phần đã xong trước mốc 1 (chỉ để GV tham khảo, không thay cho kết quả chấm):

- [x] I1  - [x] I2  - [x] I3  - [x] Endpoint GET /api/showtimes/{id}
- [x] F1  - [x] F2  - [x] F3  - [x] API khách hàng (tạo, xem, danh sách, validate, lỗi)

Ghi chú (nếu có):

## Pha 2 (được dùng AI)

### Cách bạn chống bán vượt số ghế khi nhiều người đặt cùng lúc

Chọn khoá bi quan mức dòng (pessimistic lock): `ShowtimeRepository.findByIdForUpdate` dùng `@Lock(PESSIMISTIC_WRITE)` sinh `SELECT ... FOR UPDATE`. Trong `BookingService.create` (một `@Transactional`), request nào cũng phải khoá được dòng `showtimes` trước khi đọc `available_seats`, nên các request cùng một suất chiếu xếp hàng hoàn toàn: request sau chỉ đọc số ghế sau khi request trước commit. Kiểm tra đủ ghế, trừ ghế và lưu vé đều nằm trong cùng transaction nên không có khe hở read-then-write. Đã kiểm chứng bằng test `dongThoi_khongBanVuotGhe` (20 luồng cùng đặt một suất 10 ghế: đúng 10 thành công, 10 bị 409, ghế về 0, tổng vé CONFIRMED = 10) và `khongDuGhe_tra409`.

### Cách bạn hoàn tác khi thanh toán lỗi

`PaymentGateway.charge` được gọi bên trong `@Transactional` của `BookingService.create`. Khi cổng từ chối, `FakePaymentGateway` ném `PaymentFailedException` (RuntimeException) -> Spring rollback toàn bộ transaction: booking chưa kịp insert (và kể cả `available_seats` nếu đã trừ) đều trở về trạng thái cũ. `GlobalExceptionHandler` bắt exception này và trả 402 `PAYMENT_FAILED`. Kiểm chứng bằng test `thanhToanBiTuChoi_hoanTacDuLieu`: sau request bị 402, ghế vẫn nguyên và không có vé CONFIRMED nào.

### Test bạn đã viết (tên lớp, tên test, mỗi test kiểm tra điều gì)

Lớp `BookingApiTest` (src/test/java/vn/rikkei/cinemabox/BookingApiTest.java), mỗi test tự tạo movie/room/showtime/customer riêng nên không phụ thuộc dữ liệu mẫu:

- `datVeHopLe_tra201_vaTruGhe`: đặt vé hợp lệ trả 201 đúng body, trừ ghế, vé CONFIRMED có payment_ref.
- `goldDuocGiam10PhanTram`: khách GOLD được giảm 10% (300000 -> 270000).
- `thanhToanBiTuChoi_hoanTacDuLieu`: thanh toán bị từ chối -> 402 PAYMENT_FAILED, ghế không đổi, không có vé CONFIRMED (test bắt buộc của đề).
- `khongDuGhe_tra409`: đặt vượt ghế -> 409 NOT_ENOUGH_SEATS, dữ liệu không đổi.
- `khongTonTai_tra404`: customerId/showtimeId không tồn tại -> 404 NOT_FOUND.
- `duLieuSai_tra400`: quantity 0, 11, thiếu trường -> 400 VALIDATION_FAILED.
- `dongThoi_khongBanVuotGhe`: 20 luồng đồng thời đặt 1 suất 10 ghế -> đúng 10 vé, không vượt, không lỗi lạ (test đồng thời 4.3.4c).
- `huyVe_traLaiGhe`: huỷ vé CONFIRMED -> 200 status CANCELLED, ghế được trả; huỷ lại -> 409 INVALID_STATE; vé không tồn tại -> 404.

### Nhật ký dùng AI

| # | Bạn hỏi AI điều gì | AI gợi ý gì | Bạn giữ / sửa / bỏ, vì sao |
|---|---|---|---|
| 1 | Chống bán vượt ghế khi đồng thời nên dùng cách nào? | Gợi ý so sánh: khoá bi quan `@Lock(PESSIMISTIC_WRITE)`, UPDATE nguyên tử có điều kiện, optimistic lock | Giữ khoá bi quan: đơn giản, đúng trên H2, dễ giải thích; đã kiểm chứng bằng test 20 luồng |
| 2 | Xử lý thanh toán lỗi thế nào? | Gọi `charge` trong transaction, để exception rollback | Giữ nguyên; kiểm chứng bằng test payment fail + đọc lại số ghế trong DB |
| 3 | Có nên trừ ghế trước khi charge không? | Gợi ý một số phương án sắp xếp | Sửa: charge trước, trừ ghế sau — dù rollback cũng an toàn, và tránh ghi DB khi thanh toán chắc chắn thất bại |
| 4 | Viết test đồng thời thế nào? | Gợi ý CountDownLatch + ExecutorService, gọi service trực tiếp | Giữ, nhưng gọi `BookingService.create` (mỗi lời gọi một transaction qua proxy) thay vì MockMvc để tránh flaky do MockMvc đa luồng |
