package ir.ebjame.barvip.data

import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

interface ApiService {

    // ---- ورود ----
    @POST("auth/otp")
    suspend fun requestOtp(@Body body: OtpRequest): OtpResponse

    @POST("auth/verify")
    suspend fun verifyOtp(@Body body: VerifyRequest): TokenResponse

    @POST("auth/logout")
    suspend fun logout(@Body body: RefreshRequest)

    // ---- حساب ----
    @GET("me")
    suspend fun me(): Me

    @GET("vehicles")
    suspend fun vehicles(): List<Vehicle>

    @PUT("me/vehicle")
    suspend fun updateVehicle(@Body body: VehicleUpdate): Me

    // ---- لوکیشن و بار ----
    @POST("location")
    suspend fun reportLocation(@Body body: LocationReport): LocationResponse

    @GET("cargos")
    suspend fun cargos(
        @Query("lat") lat: Double?,          // null → سرور آخرین لوکیشن گزارش‌شده را استفاده می‌کند
        @Query("lon") lon: Double?,
        @Query("radius") radiusKm: Int?,
        /** true: فقط بارهایی که به مقصد دلخواه راننده می‌روند */
        @Query("only_dest") onlyDest: Boolean? = null,
    ): CargoListResponse

    // ---- مقصد دلخواه ----
    @GET("destinations")
    suspend fun destinations(): DestinationList

    @PUT("destinations")
    suspend fun setDestinations(@Body body: DestinationsUpdate): DestinationList

    @GET("places")
    suspend fun places(@Query("q") q: String?): PlaceList

    @POST("cargos/stop")
    suspend fun stopTracking(): TrackingStatus

    /** شمارهٔ صاحب بار، فقط وقتی راننده دکمهٔ تماس را می‌زند (index از ۱). */
    @POST("cargos/{id}/call")
    suspend fun call(@Path("id") cargoId: Long, @Body body: CallRequest): CallResponse

    /** فقط وقتی راننده یک بار نامشخص را باز می‌کند (سقف ۱۲۰ در ساعت). */
    @GET("cargos/{id}/announcer")
    suspend fun announcer(@Path("id") cargoId: Long): Announcer

    // ---- پشتیبانی ----
    @POST("support/tickets")
    suspend fun createTicket(@Body body: NewTicketRequest): SupportTicket

    @GET("support/tickets/{id}")
    suspend fun ticket(@Path("id") id: Long, @Query("since_id") sinceId: Long?): SupportTicket

    @POST("support/tickets/{id}/messages")
    suspend fun sendSupportMessage(@Path("id") id: Long, @Body body: SupportTextRequest): SupportTicket

    @GET("support/tickets")
    suspend fun tickets(): SupportTicketList

    // ---- اخبار و اطلاعیه‌ها ----
    @GET("news")
    suspend fun news(@Query("before_id") beforeId: Long?, @Query("limit") limit: Int?): NewsList

    /** بایت‌های عکس اطلاعیه (jpeg) */
    @GET("news/{id}/image")
    suspend fun newsImage(@Path("id") id: Long): okhttp3.ResponseBody

    @POST("news/{id}/signup")
    suspend fun newsSignup(@Path("id") id: Long): NewsSignupResponse

    // ---- اشتراک و دعوت ----
    /** store=bazaar فقط در نسخهٔ کافه بازار؛ نسخهٔ سایت پارامتر را نمی‌فرستد. */
    @GET("plans")
    suspend fun plans(@Query("store") store: String? = null): List<Plan>

    @POST("payments")
    suspend fun createPayment(@Body body: PaymentRequest): PaymentResponse

    @POST("payments/bazaar/start")
    suspend fun bazaarStart(@Body body: StoreStartRequest): StoreStartResponse

    @POST("payments/bazaar/verify")
    suspend fun bazaarVerify(@Body body: StoreVerifyRequest): StoreVerifyResponse

    @GET("referrals")
    suspend fun referrals(): Referrals
}

/** مسیر refresh جدا نگه داشته شده تا در Authenticator بدون حلقه صدا زده شود. */
interface AuthRefreshService {
    @POST("auth/refresh")
    fun refresh(@Body body: RefreshRequest): retrofit2.Call<TokenResponse>
}
