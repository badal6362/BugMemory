const SYNTHETIC_GH_TOKEN = ["ghp", "FakeSampleSecret1234567890abcdef12"].join("_");

export const SAMPLE_JAVA_TRACE = `java.lang.NullPointerException: Cannot invoke "com.acme.checkout.DiscountRule.percent()" because "activeDiscount" is null (token=${SYNTHETIC_GH_TOKEN} user=alice@acme.corp from 10.24.8.19)
\tat com.acme.checkout.PricingService.applyDiscount(PricingService.java:84)
\tat com.acme.checkout.CartController.checkout(CartController.java:51)
\tat org.springframework.web.servlet.FrameworkServlet.service(FrameworkServlet.java:885)
\tat java.base/java.lang.Thread.run(Thread.java:1583)`;
