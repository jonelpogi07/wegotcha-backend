package com.wegotcha.backend.repository;

import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.support.LocalDbTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.data.domain.PageRequest;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AdminProductQueryTest extends LocalDbTest {
    @Autowired MerchantProductRepository products;
    @Autowired TestEntityManager db;

    @Test
    void searchMatchesProductOrStoreName() {
        Merchant bakery = store("Anupul Bakery");
        product(bakery, "Pandesal", true);
        product(store("Tagum Grill"), "Garlic Rice", true);
        assertEquals(List.of("Pandesal"), names("bakery", null, null));
        assertEquals(List.of("Garlic Rice"), names("RICE", null, null));
        assertEquals(List.of(), names("%", null, null));
        assertEquals(List.of("Pandesal"), names("", null, bakery.getId()));
    }

    @Test
    void outOfStockComesFirst() {
        Merchant m = store("Store");
        product(m, "Apple", true);
        product(m, "Yam", false);
        product(m, "banana", true);
        assertEquals(List.of("Yam", "Apple", "banana"), names(null, null, null));
        assertEquals(List.of("Yam"), names(null, false, null));
        assertEquals(List.of("Apple", "banana"), names(null, true, null));
        assertEquals(1, products.countByInStock(false));
        assertEquals(2, products.countByInStock(true));
    }

    private List<String> names(String q, Boolean inStock, Long merchantId) {
        return products.adminSearch(q, inStock, merchantId, PageRequest.of(0, 20)).map(MerchantProduct::getName).getContent();
    }

    private Merchant store(String name) {
        User owner = db.persist(User.builder().email(name + "@example.com").password("x").build());
        return db.persist(Merchant.builder().name(name).barangay("").city("").owner(owner).build());
    }

    private void product(Merchant m, String name, boolean inStock) {
        db.persistAndFlush(MerchantProduct.builder().merchant(m).name(name).price(10.0).inStock(inStock).build());
    }
}
