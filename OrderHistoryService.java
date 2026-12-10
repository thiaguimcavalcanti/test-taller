import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Backend of the "My orders" page: the customer's name at the top, then their orders, newest first, 20 per page.
 * Run it from this folder: java OrderHistoryService.java
 */
public class OrderHistoryService {

    /** The orders database. Each method call is one query. */
    public interface Db {
        Customer findCustomer(long customerId);

        /** All orders of a customer, newest first. */
        List<Order> ordersOf(long customerId);

        /** The items of one order. */
        List<Item> itemsOf(long orderId);

        /** The items of many orders, in one query: order id -> items. */
        Map<Long, List<Item>> itemsOfOrders(List<Long> orderIds);
    }

    public record Customer(long id, String name) {}
    public record Order(long id, long customerId, String date) {}
    public record Item(long orderId, String sku, int quantity) {}
    public record OrderView(long orderId, String date, List<Item> items) {}

    /** Most customers the cache may keep in memory. */
    public static final int CACHE_MAX = 1000;

    private final Db db;
    /** LRU cache: access order, drops the least recently used customer once it holds more than CACHE_MAX. */
    private final Map<Long, Customer> customerCache = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, Customer> eldest) {
            return size() > CACHE_MAX;
        }
    };

    public OrderHistoryService(Db db) {
        this.db = db;
    }

    /** The customer shown at the top of the page. Cached, so the database is not asked every time. */
    public Customer customer(long customerId) {
        return customerCache.computeIfAbsent(customerId, db::findCustomer);
    }

    public int cachedCustomers() {
        return customerCache.size();
    }

    /** One page of the customer's orders, newest first. The first page is 0. */
    public List<OrderView> page(long customerId, int page, int size) {
        List<Order> all = db.ordersOf(customerId);
        int from = page * size;
        if (from >= all.size()) {
            return List.of();
        }
        int to = Math.min(from + size, all.size());
        List<Order> pageOrders = all.subList(from, to);
        List<Long> orderIds = new ArrayList<>();
        for (Order order : pageOrders) {
            orderIds.add(order.id());
        }
        Map<Long, List<Item>> itemsByOrder = db.itemsOfOrders(orderIds);
        List<OrderView> views = new ArrayList<>();
        for (Order order : pageOrders) {
            views.add(new OrderView(order.id(), order.date(), itemsByOrder.getOrDefault(order.id(), List.of())));
        }
        return views;
    }

    // ---- Demo with an in-memory database. You don't need to change anything below. ----

    static class FakeDb implements Db {
        int queries = 0;

        public Customer findCustomer(long id) {
            queries++;
            return new Customer(id, "Customer " + id);
        }

        public List<Order> ordersOf(long customerId) {
            queries++;
            List<Order> orders = new ArrayList<>();
            for (int i = 45; i >= 1; i--) {
                orders.add(new Order(customerId * 1000 + i, customerId, String.format("2026-11-%02d", 1 + i % 28)));
            }
            return orders;
        }

        public List<Item> itemsOf(long orderId) {
            queries++;
            return List.of(new Item(orderId, "SKU-" + orderId, 1 + (int) (orderId % 3)));
        }

        public Map<Long, List<Item>> itemsOfOrders(List<Long> orderIds) {
            queries++;
            Map<Long, List<Item>> out = new HashMap<>();
            for (long id : orderIds) {
                out.put(id, List.of(new Item(id, "SKU-" + id, 1 + (int) (id % 3))));
            }
            return out;
        }
    }

    public static void main(String[] args) {
        FakeDb db = new FakeDb();
        OrderHistoryService service = new OrderHistoryService(db);

        System.out.println("Page 0 for " + service.customer(7).name() + ":");
        db.queries = 0;
        List<OrderView> first = service.page(7, 0, 20);
        System.out.println("  " + first.size() + " orders, " + db.queries + " database queries, first "
                + first.get(0).orderId() + ", last " + first.get(first.size() - 1).orderId());
        List<OrderView> second = service.page(7, 1, 20);
        System.out.println("Page 1: first " + second.get(0).orderId() + ", last " + second.get(second.size() - 1).orderId());

        for (long id = 1; id <= 5000; id++) {
            service.customer(id);
        }
        System.out.println("Customers in the cache after 5,000 different customers: " + service.cachedCustomers());
    }
}
