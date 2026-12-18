package com.orithos.modules.bulkprice;

import com.orithos.common.BusinessException;
import com.orithos.common.PageResult;
import com.orithos.common.PriceQuantityUtils;
import com.orithos.modules.bulkprice.mapper.BulkPriceEditMapper;
import com.orithos.modules.product.Product;
import com.orithos.modules.product.ProductRevisionService;
import com.orithos.modules.product.mapper.ProductMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class BulkPriceEditService {

    private final BulkPriceEditMapper mapper;
    private final ProductMapper productMapper;
    private final ProductRevisionService revisionService;

    public BulkPriceEditService(BulkPriceEditMapper mapper, ProductMapper productMapper,
                                ProductRevisionService revisionService) {
        this.mapper = mapper;
        this.productMapper = productMapper;
        this.revisionService = revisionService;
    }

    public PageResult<BulkPriceEditRow> page(BulkPriceEditQuery q) {
        List<BulkPriceEditRow> rows = mapper.page(q);
        if (!rows.isEmpty()) {
            List<Long> ids = rows.stream().map(BulkPriceEditRow::getProductId).toList();
            Map<Long, List<BulkPriceEditRow.BulkPriceBreak>> byProduct = new LinkedHashMap<>();
            for (BulkPriceEditMapper.PriceRow pr : mapper.listPrices(ids, q.getOutletId())) {
                byProduct.computeIfAbsent(pr.getProductId(), k -> new ArrayList<>()).add(toBreak(pr));
            }
            for (BulkPriceEditRow row : rows) {
                row.setPrices(byProduct.getOrDefault(row.getProductId(), List.of()));
            }
        }
        return PageResult.of(rows, mapper.count(q), q.getPage(), q.getSize());
    }

    @Transactional
    public void upsertPrice(Long vendorId, Long outletId, Long productId,
                            BigDecimal quantity, BigDecimal price, Long priceId) {
        if (productId == null || quantity == null || price == null) {
            throw new BusinessException("productId, quantity and price are required");
        }
        PriceQuantityUtils.validateRow(quantity, price);
        Product product = productMapper.findByIdAndOutlet(productId, vendorId, outletId);
        if (product == null) {
            throw new BusinessException(40400, "Product not found.");
        }
        BulkPriceEditMapper.PriceRow existing;
        if (priceId != null) {
            existing = mapper.findPriceById(priceId, productId, outletId);
            if (existing == null) {
                throw new BusinessException(40400, "Price not found.");
            }
        } else {
            existing = mapper.findPriceByQuantity(productId, outletId, quantity);
        }
        BigDecimal previous = existing != null ? existing.getPrice() : null;
        if (existing != null) {
            if (existing.getQuantity() == null || existing.getQuantity().compareTo(quantity) != 0) {
                throw new BusinessException(40900, "Price quantity does not match the selected row.");
            }
            if (mapper.updatePrice(existing.getPriceId(), productId, outletId, quantity, price) == 0) {
                throw new BusinessException(40900, "Price could not be updated.");
            }
        } else {
            mapper.insertPrice(productId, outletId, quantity, price);
        }
        if (previous == null || previous.compareTo(price) != 0) {
            revisionService.logPriceChanged(productId, quantity, previous, price);
        }
    }

    private static BulkPriceEditRow.BulkPriceBreak toBreak(BulkPriceEditMapper.PriceRow pr) {
        BulkPriceEditRow.BulkPriceBreak b = new BulkPriceEditRow.BulkPriceBreak();
        b.setPriceId(pr.getPriceId());
        b.setQuantity(pr.getQuantity());
        b.setPrice(pr.getPrice());
        return b;
    }

    public record PriceUpdate(
            @io.swagger.v3.oas.annotations.media.Schema(description = "Product identifier.", example = "1001")
            Long productId,
            @io.swagger.v3.oas.annotations.media.Schema(description = "Existing price row identifier, when updating.")
            Long priceId,
            @io.swagger.v3.oas.annotations.media.Schema(description = "Price break quantity.", example = "1")
            BigDecimal quantity,
            @io.swagger.v3.oas.annotations.media.Schema(description = "New selling price.", example = "25.00")
            BigDecimal price) {}
}
