package ir.ebjame.barvip.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** مدل جدید فهرست بار: بدون phone/phones، با phone_count. */
class ModelTest {

    @Test fun cargoWithoutPhones_readsPhoneCount() {
        val r = AppJson.decodeFromString(CargoListResponse.serializer(), """
            {"total":2,"subscription_active":true,"max_cargo_id":1682937,"items":[
              {"id":1682937,"from_place":"تهران","to_place":"قم","from_lat":35.68,"from_lon":51.38,"distance_km":4.7,
               "car_name":"نیسان","weight":"2.5","fare":"توافقی","phone_count":2,"description":"تماس ***",
               "verified":true,"created_at":1798000000},
              {"id":1682930,"from_place":null,"to_place":null,"from_lat":35.7,"from_lon":51.4,"distance_km":9.1,
               "car_name":null,"weight":null,"fare":null,"phone_count":0,"description":null,
               "verified":false,"created_at":1797990000}]}""")
        assertEquals(2, r.items[0].phoneCount)
        assertEquals("تماس ***", r.items[0].description)
        assertEquals(0, r.items[1].phoneCount)
        assertNull(r.items[1].fromPlace)
    }

    @Test fun announcerPhone_hasIndexNotNumber() {
        val a = AppJson.decodeFromString(Announcer.serializer(), """
            {"cargo_id":1684907,"verified":false,"phones":[{"index":2,"cargo_count":29,"first_date":"1405/08/24",
             "last_date":"1405/09/11","active_days":17,"fraud_reported":false,"risk_percent":60,"risk_level":"high"}]}""")
        assertEquals(2, a.phones[0].index)
        assertEquals(29, a.phones[0].cargoCount)
    }

    @Test fun callResponse() {
        val c = AppJson.decodeFromString(CallResponse.serializer(),
            """{"cargo_id":1682937,"index":2,"phone":"09121234567","calls_left_today":87}""")
        assertEquals("09121234567", c.phone); assertEquals(87, c.callsLeftToday)
        val n = AppJson.decodeFromString(CallResponse.serializer(),
            """{"cargo_id":1,"index":1,"phone":"+989121234567","calls_left_today":null}""")
        assertNull(n.callsLeftToday)
    }
}
