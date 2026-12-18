package com.orithos.modules.stocklist;

import com.orithos.common.CsvUtils;
import com.orithos.common.BusinessException;
import com.orithos.common.PriceQuantityUtils;
import com.orithos.modules.product.Product;
import com.orithos.modules.product.ProductService;
import com.orithos.modules.product.mapper.ProductMapper;
import com.orithos.modules.stocklist.mapper.StockListMapper;
import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

@Service
public class StockListService {

    private final StockListMapper mapper;
    private final ProductMapper productMapper;
    private final ProductService productService;

    public StockListService(StockListMapper mapper,
                            ProductMapper productMapper,
                            ProductService productService) {
        this.mapper = mapper;
        this.productMapper = productMapper;
        this.productService = productService;
    }

    public List<StockListRow> page(StockListQuery q) {
        return mapper.page(q);
    }

    public long count(StockListQuery q) {
        return mapper.count(q);
    }

    public byte[] exportCsv(StockListQuery q) {
        q.setPage(1);
        q.setSize(Integer.MAX_VALUE);
        List<StockListRow> rows = mapper.export(q);
        StringBuilder sb = new StringBuilder();
        sb.append(CsvUtils.headerRow(
                "Product", "Category", "Price Set", "Case Quantity", "Cases on Hand",
                "Items on Hand", "Quantity", "Cost", "Price", "Profit %"
        )).append('\n');
        for (StockListRow r : rows) {
            sb.append(CsvUtils.row(
                    r.getName(),
                    r.getCategoryName(),
                    r.getPriceSetName(),
                    r.getCaseQuantity(),
                    r.getCasesOnHand(),
                    r.getItemsOnHand(),
                    r.getPriceQuantity(),
                    r.getCost(),
                    r.getPrice(),
                    formatProfit(r.getCost(), r.getPrice())
            )).append('\n');
        }
        return CsvUtils.toUtf8Bytes(sb.toString());
    }

    @Transactional
    public void updateRow(Long productId, StockListUpdate body, Long vendorId, Long outletId) {
        if (productId == null || body == null) {
            throw new BusinessException(40001, "Product and update body are required.");
        }
        if (vendorId == null || outletId == null) {
            throw new BusinessException(40100, "Authenticated vendor and outlet are required.");
        }
        boolean updatesProduct = body.name() != null || body.cost() != null || body.caseQuantity() != null;
        boolean updatesPrice = body.priceId() != null
                && (body.price() != null || body.priceQuantity() != null);
        if (!updatesProduct && !updatesPrice) {
            return;
        }

        Product product = productMapper.findByIdAndOutlet(productId, vendorId, outletId);
        if (product == null) {
            throw new BusinessException(40400, "Product not found.");
        }
        if (updatesProduct) {
            if (body.name() != null) product.setName(body.name());
            if (body.cost() != null) product.setCost(body.cost());
            if (body.caseQuantity() != null) product.setCaseQuantity(body.caseQuantity());
            productService.update(product);
        }
        if (updatesPrice) {
            BigDecimal quantity = body.priceQuantity() != null ? body.priceQuantity() : BigDecimal.ONE;
            PriceQuantityUtils.validateRow(quantity, body.price());
            int updated = mapper.updatePrice(
                    body.priceId(),
                    productId,
                    vendorId,
                    outletId,
                    body.price(),
                    quantity
            );
            if (updated == 0) {
                throw new BusinessException(40400, "Price row not found.");
            }
        }
    }

    private static String formatProfit(BigDecimal cost, BigDecimal price) {
        if (cost == null || price == null || price.compareTo(BigDecimal.ZERO) <= 0) {
            return "";
        }
        BigDecimal profit = price.subtract(cost)
                .divide(price, 4, RoundingMode.HALF_UP)
                .multiply(BigDecimal.valueOf(100));
        return profit.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    public record StockListUpdate(
            @Schema(description = "Product display name.")
            String name,
            @Schema(description = "Unit cost.", example = "12.50")
            BigDecimal cost,
            @Schema(description = "Units per case.", example = "6")
            BigDecimal caseQuantity,
            @Schema(description = "Product price row identifier to update.", example = "77")
            Long priceId,
            @Schema(description = "New price.", example = "24.99")
            BigDecimal price,
            @Schema(description = "Pricing tier quantity for the price.", example = "1")
            BigDecimal priceQuantity
    ) {}
}
