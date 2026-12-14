package at.htl.boundary;

import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.Test;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;

@QuarkusTest
class FrontendCacheTest {
    @Test
    void pagesAndLocalAssetsRequireRevalidation() {
        for (String path : new String[]{"/", "/index.html", "/dashboard.html", "/scripts/script.js",
                "/scripts/dashboard.js", "/scripts/availability.js", "/scripts/frontend-logic.js",
                "/styles/style.css", "/styles/dashboard.css"}) {
            given().get(path).then().statusCode(200)
                    .header("Cache-Control", allOf(containsString("no-cache"), not(containsString("immutable"))));
        }
    }
}
