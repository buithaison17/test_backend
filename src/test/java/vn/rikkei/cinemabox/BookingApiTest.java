package vn.rikkei.cinemabox;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import vn.rikkei.cinemabox.booking.BookingRepository;
import vn.rikkei.cinemabox.booking.BookingService;
import vn.rikkei.cinemabox.booking.CreateBookingRequest;
import vn.rikkei.cinemabox.booking.InvalidStateException;
import vn.rikkei.cinemabox.booking.NotEnoughSeatsException;
import vn.rikkei.cinemabox.customer.Customer;
import vn.rikkei.cinemabox.customer.CustomerRepository;
import vn.rikkei.cinemabox.movie.Movie;
import vn.rikkei.cinemabox.movie.MovieRepository;
import vn.rikkei.cinemabox.payment.PaymentFailedException;
import vn.rikkei.cinemabox.showtime.Room;
import vn.rikkei.cinemabox.showtime.RoomRepository;
import vn.rikkei.cinemabox.showtime.Showtime;
import vn.rikkei.cinemabox.showtime.ShowtimeRepository;

/**
 * Test cho API đặt vé (Mục 4.3.3, 4.3.4c).
 * Mỗi test tự tạo movie/room/showtime/customer riêng nên không phụ thuộc dữ liệu mẫu.
 */
@SpringBootTest
@AutoConfigureMockMvc
class BookingApiTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private BookingService bookingService;

    @Autowired
    private BookingRepository bookingRepository;

    @Autowired
    private ShowtimeRepository showtimeRepository;

    @Autowired
    private CustomerRepository customerRepository;

    @Autowired
    private MovieRepository movieRepository;

    @Autowired
    private RoomRepository roomRepository;

    // ---------- helpers ----------

    private Customer newCustomer(String memberLevel) {
        Customer c = new Customer();
        c.setFullName("Test " + UUID.randomUUID().toString().substring(0, 8));
        c.setEmail(UUID.randomUUID().toString().substring(0, 8) + "@test.dev");
        c.setMemberLevel(memberLevel);
        return customerRepository.save(c);
    }

    private Showtime newShowtime(long price, int seats) {
        Movie m = new Movie();
        m.setTitle("Phim test " + UUID.randomUUID().toString().substring(0, 8));
        m.setGenre("ACTION");
        m.setDurationMin(100);
        m.setAgeRating("T13");
        m.setReleaseDate(LocalDate.of(2026, 1, 1));
        m = movieRepository.save(m);

        Room r = new Room();
        r.setName("Phong test " + UUID.randomUUID().toString().substring(0, 8));
        r.setTotalSeats(seats);
        r = roomRepository.save(r);

        Showtime s = new Showtime();
        s.setMovie(m);
        s.setRoom(r);
        s.setStartTime(LocalDateTime.of(2026, 12, 10, 20, 0));
        s.setPrice(price);
        s.setAvailableSeats(seats);
        return showtimeRepository.save(s);
    }

    private int seatsOf(Long showtimeId) {
        return showtimeRepository.findById(showtimeId).orElseThrow().getAvailableSeats();
    }

    private long confirmedQuantityOf(Long showtimeId) {
        return bookingRepository.findByShowtimeId(showtimeId).stream()
                .filter(b -> "CONFIRMED".equals(b.getStatus()))
                .mapToLong(b -> b.getQuantity())
                .sum();
    }

    // ---------- tests ----------

    @Test
    void datVeHopLe_tra201_vaTruGhe() throws Exception {
        Customer c = newCustomer("STANDARD");
        Showtime s = newShowtime(100_000, 10);

        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":" + c.getId() + ",\"showtimeId\":" + s.getId() + ",\"quantity\":2}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.customerId").value(c.getId()))
                .andExpect(jsonPath("$.showtimeId").value(s.getId()))
                .andExpect(jsonPath("$.quantity").value(2))
                .andExpect(jsonPath("$.totalAmount").value(200_000))
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.paymentRef").isNotEmpty());

        assertEquals(8, seatsOf(s.getId()));
        assertEquals(2, confirmedQuantityOf(s.getId()));
    }

    @Test
    void goldDuocGiam10PhanTram() throws Exception {
        Customer c = newCustomer("GOLD");
        Showtime s = newShowtime(100_000, 10);

        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":" + c.getId() + ",\"showtimeId\":" + s.getId() + ",\"quantity\":3}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.totalAmount").value(270_000)); // 300000 * 0.9
    }

    @Test
    void thanhToanBiTuChoi_hoanTacDuLieu() throws Exception {
        Customer c = newCustomer("STANDARD");
        // 200000 * 6 = 1.200.000 > hạn mức 1.000.000 -> cổng thanh toán từ chối
        Showtime s = newShowtime(200_000, 10);

        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":" + c.getId() + ",\"showtimeId\":" + s.getId() + ",\"quantity\":6}"))
                .andExpect(status().isPaymentRequired())
                .andExpect(jsonPath("$.error").value("PAYMENT_FAILED"));

        // Dữ liệu phải nguyên vẹn: ghế không đổi, không có vé CONFIRMED nào
        assertEquals(10, seatsOf(s.getId()));
        assertEquals(0, confirmedQuantityOf(s.getId()));
    }

    @Test
    void khongDuGhe_tra409() throws Exception {
        Customer c = newCustomer("STANDARD");
        Showtime s = newShowtime(50_000, 2);

        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":" + c.getId() + ",\"showtimeId\":" + s.getId() + ",\"quantity\":3}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("NOT_ENOUGH_SEATS"));

        assertEquals(2, seatsOf(s.getId()));
        assertEquals(0, confirmedQuantityOf(s.getId()));
    }

    @Test
    void khongTonTai_tra404() throws Exception {
        Customer c = newCustomer("STANDARD");
        Showtime s = newShowtime(50_000, 5);

        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":999999,\"showtimeId\":" + s.getId() + ",\"quantity\":1}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));

        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":" + c.getId() + ",\"showtimeId\":999999,\"quantity\":1}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void duLieuSai_tra400() throws Exception {
        Customer c = newCustomer("STANDARD");
        Showtime s = newShowtime(50_000, 5);

        // quantity = 0
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":" + c.getId() + ",\"showtimeId\":" + s.getId() + ",\"quantity\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"));

        // quantity = 11
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":" + c.getId() + ",\"showtimeId\":" + s.getId() + ",\"quantity\":11}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"));

        // thiếu trường
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":" + c.getId() + "}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"));

        assertEquals(5, seatsOf(s.getId()));
    }

    @Test
    void dongThoi_khongBanVuotGhe() throws Exception {
        Customer c = newCustomer("STANDARD");
        Showtime s = newShowtime(50_000, 10);
        int threads = 20;

        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger success = new AtomicInteger();
        AtomicInteger notEnough = new AtomicInteger();
        AtomicInteger other = new AtomicInteger();

        List<Future<?>> futures = new java.util.ArrayList<>();
        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    bookingService.create(new CreateBookingRequest(c.getId(), s.getId(), 1));
                    success.incrementAndGet();
                } catch (NotEnoughSeatsException e) {
                    notEnough.incrementAndGet();
                } catch (Exception e) {
                    other.incrementAndGet();
                }
            }));
        }
        ready.await();
        start.countDown();
        for (Future<?> f : futures) {
            f.get(30, TimeUnit.SECONDS);
        }
        pool.shutdown();

        assertEquals(0, other.get(), "Không được có lỗi ngoài NOT_ENOUGH_SEATS");
        assertEquals(10, success.get(), "Chỉ được bán đúng 10 vé");
        assertEquals(10, notEnough.get());
        assertEquals(0, seatsOf(s.getId()));
        assertEquals(10, confirmedQuantityOf(s.getId()));
    }

    @Test
    void huyVe_traLaiGhe() throws Exception {
        Customer c = newCustomer("STANDARD");
        Showtime s = newShowtime(50_000, 10);

        // Đặt 3 vé qua API
        String body = "{\"customerId\":" + c.getId() + ",\"showtimeId\":" + s.getId() + ",\"quantity\":3}";
        var result = mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andReturn();
        Long bookingId = com.jayway.jsonpath.JsonPath.read(result.getResponse().getContentAsString(), "$.id");
        assertEquals(7, seatsOf(s.getId()));

        // Huỷ vé -> 200, status CANCELLED, ghế trả lại
        mvc.perform(post("/api/bookings/" + bookingId + "/cancel"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
        assertEquals(10, seatsOf(s.getId()));
        assertEquals(0, confirmedQuantityOf(s.getId()));

        // Huỷ lần nữa -> 409 INVALID_STATE
        mvc.perform(post("/api/bookings/" + bookingId + "/cancel"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("INVALID_STATE"));

        // Vé không tồn tại -> 404
        mvc.perform(post("/api/bookings/999999/cancel"))
                .andExpect(status().isNotFound());
    }
}
