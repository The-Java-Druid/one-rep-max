package com.javadruid.onerepmax.billing;

import android.app.Activity;
import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.billingclient.api.AcknowledgePurchaseParams;
import com.android.billingclient.api.BillingClient;
import com.android.billingclient.api.BillingClientStateListener;
import com.android.billingclient.api.BillingFlowParams;
import com.android.billingclient.api.BillingResult;
import com.android.billingclient.api.PendingPurchasesParams;
import com.android.billingclient.api.ProductDetails;
import com.android.billingclient.api.Purchase;
import com.android.billingclient.api.PurchasesUpdatedListener;
import com.android.billingclient.api.QueryProductDetailsParams;
import com.android.billingclient.api.QueryPurchasesParams;
import com.javadruid.onerepmax.preferences.OneRepMaxPreferences;

import java.util.Collections;
import java.util.List;

public class BillingManager implements PurchasesUpdatedListener {

    private static final String TAG = "OneRepMaxBilling";
    public static final String PRODUCT_ID_REMOVE_ADS = "remove_ads";

    public interface EntitlementListener {
        void onEntitlementUpdated(boolean isAdFree);
    }

    private final BillingClient billingClient;
    private final OneRepMaxPreferences preferences;
    private final EntitlementListener entitlementListener;
    @Nullable
    private ProductDetails removeAdsProductDetails;

    public BillingManager(@NonNull Context context,
                          @NonNull OneRepMaxPreferences preferences,
                          @NonNull EntitlementListener listener) {
        this.preferences = preferences;
        this.entitlementListener = listener;

        PendingPurchasesParams pendingParams = PendingPurchasesParams.newBuilder()
                .enableOneTimeProducts()
                .build();

        this.billingClient = BillingClient.newBuilder(context)
                .setListener(this)
                .enablePendingPurchases(pendingParams)
                .enableAutoServiceReconnection()
                .build();
    }

    public void startConnection() {
        if (billingClient.isReady()) {
            queryProductDetails();
            queryExistingPurchases();
            return;
        }

        billingClient.startConnection(new BillingClientStateListener() {
            @Override
            public void onBillingSetupFinished(@NonNull BillingResult billingResult) {
                if (billingResult.getResponseCode() == BillingClient.BillingResponseCode.OK) {
                    Log.i(TAG, "Billing service connected.");
                    queryProductDetails();
                    queryExistingPurchases();
                } else {
                    Log.w(TAG, "Billing setup failed: " + billingResult.getDebugMessage());
                }
            }

            @Override
            public void onBillingServiceDisconnected() {
                // Handled automatically via enableAutoServiceReconnection()
                Log.w(TAG, "Billing service disconnected.");
            }
        });
    }

    private void queryProductDetails() {
        QueryProductDetailsParams.Product product = QueryProductDetailsParams.Product.newBuilder()
                .setProductId(PRODUCT_ID_REMOVE_ADS)
                .setProductType(BillingClient.ProductType.INAPP)
                .build();

        QueryProductDetailsParams params = QueryProductDetailsParams.newBuilder()
                .setProductList(Collections.singletonList(product))
                .build();

        billingClient.queryProductDetailsAsync(params, (billingResult, queryProductDetailsResult) -> {
            if (billingResult.getResponseCode() == BillingClient.BillingResponseCode.OK) {
                List<ProductDetails> detailsList = queryProductDetailsResult.getProductDetailsList();
                if (!detailsList.isEmpty()) {
                    removeAdsProductDetails = detailsList.get(0);
                    Log.i(TAG, "Loaded product details: " + removeAdsProductDetails.getTitle());
                }
            }
        });
    }

    public void queryExistingPurchases() {
        QueryPurchasesParams params = QueryPurchasesParams.newBuilder()
                .setProductType(BillingClient.ProductType.INAPP)
                .build();

        billingClient.queryPurchasesAsync(params, (billingResult, purchases) -> {
            if (billingResult.getResponseCode() != BillingClient.BillingResponseCode.OK) {
                return;
            }

            boolean ownsRemoveAds = ownsRemoveAds(purchases);
            if(ownsRemoveAds)
                updateEntitlement();
        });
    }

    private boolean ownsRemoveAds(List<Purchase> purchases) {
        boolean ownsRemoveAds = false;
        for (Purchase purchase : purchases) {
            if (purchase.getProducts().contains(PRODUCT_ID_REMOVE_ADS)
                    && purchase.getPurchaseState() == Purchase.PurchaseState.PURCHASED) {
                ownsRemoveAds = true;
                acknowledgeIfNeeded(purchase);
            }
        }
        return ownsRemoveAds;
    }

    public boolean launchRemoveAdsFlow(@NonNull Activity activity) {
        if (removeAdsProductDetails == null) {
            Log.w(TAG, "Product details not ready yet.");
            queryProductDetails();
            return false;
        }

        BillingFlowParams.ProductDetailsParams productDetailsParams =
                BillingFlowParams.ProductDetailsParams.newBuilder()
                        .setProductDetails(removeAdsProductDetails)
                        .build();

        BillingFlowParams flowParams = BillingFlowParams.newBuilder()
                .setProductDetailsParamsList(Collections.singletonList(productDetailsParams))
                .build();

        BillingResult result = billingClient.launchBillingFlow(activity, flowParams);
        return result.getResponseCode() == BillingClient.BillingResponseCode.OK;
    }

    @Override
    public void onPurchasesUpdated(@NonNull BillingResult billingResult,
                                   @Nullable List<Purchase> purchases) {
        int responseCode = billingResult.getResponseCode();
        if (responseCode == BillingClient.BillingResponseCode.OK && purchases != null) {
            for (Purchase purchase : purchases) {
                handlePurchase(purchase);
            }
        } else if (responseCode == BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED) {
            queryExistingPurchases();
        } else if (responseCode == BillingClient.BillingResponseCode.USER_CANCELED) {
            Log.i(TAG, "User canceled purchase flow.");
        } else {
            Log.w(TAG, "Purchase error (" + responseCode + "): " + billingResult.getDebugMessage());
        }
    }

    private void handlePurchase(@NonNull Purchase purchase) {
        if (purchase.getProducts().contains(PRODUCT_ID_REMOVE_ADS)
                && purchase.getPurchaseState() == Purchase.PurchaseState.PURCHASED) {
            acknowledgeIfNeeded(purchase);
            updateEntitlement();
        }
    }

    private void acknowledgeIfNeeded(@NonNull Purchase purchase) {
        if (purchase.isAcknowledged()) {
            return;
        }
        AcknowledgePurchaseParams params = AcknowledgePurchaseParams.newBuilder()
                .setPurchaseToken(purchase.getPurchaseToken())
                .build();

        billingClient.acknowledgePurchase(params, billingResult -> {
            if (billingResult.getResponseCode() == BillingClient.BillingResponseCode.OK) {
                Log.i(TAG, "Purchase acknowledged successfully.");
            }
        });
    }

    private void updateEntitlement() {
        if (!preferences.isAdFree()) {
            preferences.setAdFree();
        }
        entitlementListener.onEntitlementUpdated(true);
    }

    public void destroy() {
        if (billingClient.isReady()) {
            billingClient.endConnection();
        }
    }
}