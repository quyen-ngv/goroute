package com.ds.goroute.service.geo;

import com.ds.goroute.dto.response.GeoSearchResultResponse;
import com.ds.goroute.entity.GeoSearchEntry;
import com.ds.goroute.repository.GeoSearchEntryRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The free province/ward name search behind GET /v1/api/public/geo/search. */
class GeoNameSearchTest {

    private final GeoSearchEntryRepository repository = mock(GeoSearchEntryRepository.class);
    private final GeoNameSearch search = new GeoNameSearch(repository);

    @BeforeEach
    void setUp() {
        when(repository.findAll()).thenReturn(List.of(
                province("01", "Hà Nội", "Thành phố Hà Nội"),
                province("79", "Hồ Chí Minh", "Thành phố Hồ Chí Minh"),
                ward("00070", "Hoàn Kiếm", "Phường Hoàn Kiếm, Hà Nội", "Hà Nội"),
                ward("00100", "Hà Đông", "Phường Hà Đông, Hà Nội", "Hà Nội"),
                ward("08000", "Xà Phìn", "Xã Xà Phìn, Tuyên Quang", "Tuyên Quang"),
                ward("26000", "Côn Đảo", "Đặc khu Côn Đảo, Hồ Chí Minh", "Hồ Chí Minh"),
                province("66", "Đắk Lắk", "Tỉnh Đắk Lắk"),
                ward("22000", "Tuy An Đông", "Xã Tuy An Đông, Đắk Lắk", "Đắk Lắk")));
    }

    @Test
    void findsAWardTypedWithItsProvinceIncludingTheFormerOne() {
        assertThat(codes(search.search("tuy an đông phú yên", 8))).containsExactly("22000");
        assertThat(codes(search.search("Xã Tuy An Đông, Tỉnh Phú Yên", 8))).containsExactly("22000");
        assertThat(codes(search.search("tuy an dong dak lak", 8))).containsExactly("22000");
        // A province that is not the ward's does not match.
        assertThat(search.search("tuy an dong ha noi", 8)).isEmpty();
    }

    @Test
    void aProvinceAnswersToTheNamesItAbsorbed() {
        assertThat(codes(search.search("Phú Yên", 8))).first().isEqualTo("66");
    }

    @Test
    void matchesWithoutAccents() {
        assertThat(codes(search.search("hoan kiem", 8))).containsExactly("00070");
        assertThat(codes(search.search("HOÀN KIẾM", 8))).containsExactly("00070");
    }

    @Test
    void stripsTheAdministrativePrefix() {
        assertThat(codes(search.search("Phường Hoàn Kiếm", 8))).containsExactly("00070");
        assertThat(codes(search.search("thanh pho ho chi minh", 8))).first().isEqualTo("79");
        assertThat(codes(search.search("Đặc khu Côn Đảo", 8))).containsExactly("26000");
        assertThat(codes(search.search("Tỉnh Hà Nội", 8))).first().isEqualTo("01");
    }

    @Test
    void keepsANameThatStartsLikeAPrefix() {
        assertThat(codes(search.search("Xà Phìn", 8))).containsExactly("08000");
        assertThat(codes(search.search("xã xà phìn", 8))).containsExactly("08000");
    }

    @Test
    void ranksExactAndPrefixFirstAndProvincesBeforeWards() {
        // "ha" is a prefix of the province Hà Nội and the ward Hà Đông: the province comes first.
        assertThat(codes(search.search("ha", 8))).startsWith("01", "00100");
        // Exact ward name beats a province that merely contains the text.
        assertThat(codes(search.search("ha dong", 8))).first().isEqualTo("00100");
    }

    @Test
    void returnsNothingBelowTwoCharactersAndHonoursTheLimit() {
        assertThat(search.search("h", 8)).isEmpty();
        assertThat(search.search("Phường ", 8)).isEmpty();
        assertThat(search.search("h", 8)).isEmpty();
        assertThat(search.search("a", 1)).isEmpty();
        assertThat(search.search("ha", 1)).hasSize(1);
    }

    @Test
    void fillsTheResponseAndLoadsTheListOnce() {
        GeoSearchResultResponse ward = search.search("hoan kiem", 8).get(0);
        search.search("ha noi", 8);

        assertThat(ward.getType()).isEqualTo("WARD");
        assertThat(ward.getFullName()).isEqualTo("Phường Hoàn Kiếm, Hà Nội");
        assertThat(ward.getProvinceName()).isEqualTo("Hà Nội");
        assertThat(ward.getBbox()).containsExactly(105.0, 21.0, 106.0, 22.0);
        verify(repository, times(1)).findAll();
    }

    private static List<String> codes(List<GeoSearchResultResponse> results) {
        return results.stream().map(GeoSearchResultResponse::getCode).toList();
    }

    private static GeoSearchEntry province(String code, String name, String fullName) {
        return entry("PROVINCE", code, name, fullName, name);
    }

    private static GeoSearchEntry ward(String code, String name, String fullName, String provinceName) {
        return entry("WARD", code, name, fullName, provinceName);
    }

    private static GeoSearchEntry entry(String type, String code, String name, String fullName, String provinceName) {
        return GeoSearchEntry.builder()
                .type(type).code(code).name(name).fullName(fullName).provinceName(provinceName)
                .latitude(21.5).longitude(105.5)
                .minLng(105.0).minLat(21.0).maxLng(106.0).maxLat(22.0)
                .build();
    }
}
