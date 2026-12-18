package com.orithos.modules.stocktake;

import com.orithos.common.BusinessException;
import com.orithos.modules.product.Product;
import com.orithos.modules.product.mapper.ProductMapper;
import com.orithos.modules.register.Outlet;
import com.orithos.modules.register.OutletMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

@Service
public class StocktakeService {

    private final StocktakeMapper mapper;
    private final OutletMapper outletMapper;
    private final ProductMapper productMapper;

    public StocktakeService(StocktakeMapper mapper, OutletMapper outletMapper, ProductMapper productMapper) {
        this.mapper = mapper;
        this.outletMapper = outletMapper;
        this.productMapper = productMapper;
    }

    /** Start or resume an in-progress express stocktake for the given outlet. */
    @Transactional
    public ExpressStocktakeDetail startExpress(Long vendorId, Long outletId) {
        Outlet outlet = requireOutletForVendor(vendorId, outletId);

        Stocktake stocktake = mapper.findInProgressExpress(outletId);
        if (stocktake == null) {
            stocktake = new Stocktake();
            stocktake.setName("Express Stocktake");
            stocktake.setType("EXPRESS");
            stocktake.setOutletId(outletId);
            stocktake.setStatus("IN_PROGRESS");
            stocktake.setDisplayExpected(false);
            stocktake.setApplied(false);
            mapper.insert(stocktake);
        }

        return toExpressDetail(stocktake, outlet.getName(), vendorId, outletId);
    }

    public ExpressStocktakeDetail getExpressDetail(Long vendorId, Long outletId, Long id) {
        Stocktake stocktake = requireStocktake(vendorId, outletId, id);
        Outlet outlet = outletMapper.findByIdAndVendor(outletId, vendorId);
        String outletName = outlet != null ? outlet.getName() : "";
        return toExpressDetail(stocktake, outletName, vendorId, outletId);
    }

    public List<StocktakeProductSearchHit> searchProducts(Long vendorId, Long outletId,
                                                          Long stocktakeId, String query) {
        requireStocktake(vendorId, outletId, stocktakeId);
        String term = query == null ? "" : query.trim();
        if (term.isEmpty()) {
            return List.of();
        }
        return mapper.searchProductsForOutlet(term, vendorId, outletId, 20);
    }

    @Transactional
    public ExpressStocktakeDetail scanProduct(Long vendorId, Long outletId,
                                              Long stocktakeId, ScanProductRequest req) {
        Stocktake stocktake = requireStocktake(vendorId, outletId, stocktakeId);
        if (!"IN_PROGRESS".equals(stocktake.getStatus())) {
            throw new BusinessException("Stocktake is not in progress");
        }

        Product product = resolveProduct(vendorId, outletId, req);
        addOrIncrementProduct(stocktake, product);

        Outlet outlet = outletMapper.findByIdAndVendor(outletId, vendorId);
        return toExpressDetail(stocktake, outlet != null ? outlet.getName() : "",
                vendorId, outletId);
    }

    private Product resolveProduct(Long vendorId, Long outletId, ScanProductRequest req) {
        if (req.getProductId() != null) {
            Product product = productMapper.findByIdAndOutlet(req.getProductId(), vendorId, outletId);
            if (product == null || !"ACTIVE".equals(product.getStatus())) {
                throw new BusinessException("Product not found");
            }
            return product;
        }

        String query = req.getQuery() == null ? "" : req.getQuery().trim();
        if (query.isEmpty()) {
            throw new BusinessException("Product is required");
        }

        Product byBarcode = mapper.findProductByBarcodeForOutlet(query, vendorId, outletId);
        if (byBarcode != null) {
            return byBarcode;
        }

        List<StocktakeProductSearchHit> hits =
                mapper.searchProductsForOutlet(query, vendorId, outletId, 2);
        if (hits.isEmpty()) {
            throw new BusinessException("No matching product found");
        }
        if (hits.size() > 1) {
            throw new BusinessException("Multiple products match — select one from the list");
        }

        Product product = productMapper.findByIdAndOutlet(hits.get(0).getId(), vendorId, outletId);
        if (product == null || !"ACTIVE".equals(product.getStatus())) {
            throw new BusinessException("Product not found");
        }
        return product;
    }

    private void addOrIncrementProduct(Stocktake stocktake, Product product) {
        int updated = mapper.incrementActualCount(
                stocktake.getId(),
                product.getId(),
                BigDecimal.ONE);
        if (updated > 0) {
            return;
        }

        BigDecimal expected = mapper.findInventoryQuantity(product.getId(), stocktake.getOutletId());
        if (expected == null) {
            expected = BigDecimal.ZERO;
        }
        BigDecimal cost = product.getCost() != null ? product.getCost() : BigDecimal.ZERO;
        BigDecimal caseQty = product.getCaseQuantity() != null ? product.getCaseQuantity() : BigDecimal.ONE;

        StocktakeProduct line = new StocktakeProduct();
        line.setStocktakeId(stocktake.getId());
        line.setProductId(product.getId());
        line.setCost(cost);
        line.setCaseQuantity(caseQty);
        line.setScanned(true);
        line.setExpectedCount(expected);
        line.setExpectedValue(expected.multiply(cost));
        line.setActualCount(BigDecimal.ONE);
        line.setActualValue(cost);
        mapper.insertProduct(line);
    }

    private Stocktake requireStocktake(Long vendorId, Long outletId, Long id) {
        Stocktake stocktake = mapper.findByIdAndOutlet(id, vendorId, outletId);
        if (stocktake == null) {
            throw new BusinessException(40400, "Stocktake not found");
        }
        return stocktake;
    }

    private Outlet requireOutletForVendor(Long vendorId, Long outletId) {
        if (vendorId == null || outletId == null) {
            throw new BusinessException(40100, "Authenticated vendor and outlet are required.");
        }
        Outlet outlet = outletMapper.findByIdAndVendor(outletId, vendorId);
        if (outlet == null || outlet.getDeletedAt() != null) {
            throw new BusinessException(40400, "Outlet not found");
        }
        return outlet;
    }

    private ExpressStocktakeDetail toExpressDetail(Stocktake stocktake, String outletName,
                                                   Long vendorId, Long outletId) {
        ExpressStocktakeDetail detail = new ExpressStocktakeDetail();
        detail.setId(stocktake.getId());
        detail.setName(stocktake.getName());
        detail.setOutletId(stocktake.getOutletId());
        detail.setOutletName(outletName);
        detail.setStatus(stocktake.getStatus());
        detail.setType(stocktake.getType());
        detail.setDisplayExpected(stocktake.getDisplayExpected());
        detail.setProducts(mapper.findProductLinesForOutlet(stocktake.getId(), vendorId, outletId));
        return detail;
    }
}
