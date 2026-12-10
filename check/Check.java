import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.tools.ToolProvider;

/**
 * Run from the repository folder: java check/Check.java
 * Shows which of the 3 fixes work, for the interviewer. Do not edit anything in check/.
 * Each check is independent and uses its own database, not the demo one.
 */
public class Check {
    static Class<?> service, db, customer, order, item;
    static Method customerM, cachedM, pageM;

    /** A database for the checks: counts queries per method. Customer c has `orders` orders, newest first. */
    static class Counting {
        final Map<String, Integer> calls = new HashMap<>();
        final int orders;

        Counting(int orders) {
            this.orders = orders;
        }

        int total() {
            return calls.values().stream().mapToInt(Integer::intValue).sum();
        }

        Object make(Class<?> type, Object... args) throws Exception {
            Constructor<?> c = type.getDeclaredConstructors()[0];
            c.setAccessible(true);
            return c.newInstance(args);
        }

        Object item(long orderId) throws Exception {
            return make(item, orderId, "SKU-" + orderId, (int) (orderId % 5) + 1);
        }

        Object proxy() {
            return Proxy.newProxyInstance(db.getClassLoader(), new Class<?>[]{db}, (p, m, a) -> {
                calls.merge(m.getName(), 1, Integer::sum);
                switch (m.getName()) {
                    case "findCustomer":
                        return make(customer, (long) a[0], "C" + a[0]);
                    case "ordersOf": {
                        List<Object> list = new ArrayList<>();
                        for (int i = orders; i >= 1; i--) list.add(make(order, (long) a[0] * 1000 + i, (long) a[0], "d" + i));
                        return list;
                    }
                    case "itemsOf":
                        return List.of(item((long) a[0]));
                    case "itemsOfOrders": {
                        Map<Long, List<Object>> out = new HashMap<>();
                        for (Object id : (List<?>) a[0]) out.put((Long) id, List.of(item((Long) id)));
                        return out;
                    }
                    case "hashCode":
                        return System.identityHashCode(p);
                    case "equals":
                        return p == a[0];
                    case "toString":
                        return "CheckDb";
                    default:
                        throw new UnsupportedOperationException(m.getName());
                }
            });
        }
    }

    static Object newService(Counting c) throws Exception {
        Constructor<?> k = service.getDeclaredConstructor(db);
        k.setAccessible(true);
        return k.newInstance(c.proxy());
    }

    static List<?> page(Object s, long customerId, int page, int size) throws Exception {
        return (List<?>) pageM.invoke(s, customerId, page, size);
    }

    static Object field(Object record, String name) throws Exception {
        Method m = record.getClass().getDeclaredMethod(name);
        m.setAccessible(true);
        return m.invoke(record);
    }

    /** Fix 1: at most 1,000 customers in memory, and the ones used most recently stay. */
    static boolean checkCache() throws Exception {
        Counting c = new Counting(3);
        Object s = newService(c);
        for (long id = 1; id <= 1000; id++) customerM.invoke(s, id);
        int before = c.calls.getOrDefault("findCustomer", 0);
        customerM.invoke(s, 1L);                       // 1,000 cached: customer 1 comes from the cache
        boolean fullKept = c.calls.getOrDefault("findCustomer", 0) == before;
        customerM.invoke(s, 1001L);                    // the cache is full: customer 2 is the least recent
        before = c.calls.getOrDefault("findCustomer", 0);
        customerM.invoke(s, 1L);                       // used recently: must still come from the cache
        boolean recentKept = fullKept && c.calls.getOrDefault("findCustomer", 0) == before;
        for (long id = 1002; id <= 5000; id++) customerM.invoke(s, id);
        int size = (int) cachedM.invoke(s);
        Object again = customerM.invoke(s, 77L);       // forgotten long ago: must still work
        return size > 0 && size <= 1000 && recentKept && "C77".equals(field(again, "name"));
    }

    /** Fix 2: one page costs at most 2 queries, and each order still has its own items. */
    static boolean checkQueries() throws Exception {
        Counting c = new Counting(45);
        Object s = newService(c);
        List<?> views = page(s, 3, 0, 20);
        if (views.isEmpty() || c.total() > 2) return false;
        for (Object v : views) {
            long id = (long) field(v, "orderId");
            List<?> items = (List<?>) field(v, "items");
            if (items.size() != 1 || (long) field(items.get(0), "orderId") != id) return false;
        }
        return true;
    }

    /** Fix 3: across pages every order appears exactly once, newest first, 20 per page. */
    static boolean checkPages() throws Exception {
        Counting c = new Counting(45);
        Object s = newService(c);
        List<Long> seen = new ArrayList<>();
        int[] sizes = new int[4];
        for (int p = 0; p < 4; p++) {
            List<?> views = page(s, 3, p, 20);
            sizes[p] = views.size();
            for (Object v : views) seen.add((long) field(v, "orderId"));
        }
        List<Long> expected = new ArrayList<>();
        for (int i = 45; i >= 1; i--) expected.add(3000L + i);
        return sizes[0] == 20 && sizes[1] == 20 && sizes[2] == 5 && sizes[3] == 0 && seen.equals(expected);
    }

    static String digest(String... paths) throws Exception {
        MessageDigest h = MessageDigest.getInstance("SHA-256");
        for (String p : paths) {
            h.update((p + "\0").getBytes("UTF-8"));
            h.update(Files.readAllBytes(Path.of(p)));
        }
        StringBuilder s = new StringBuilder();
        for (byte b : h.digest()) s.append(String.format("%02x", b));
        return s.substring(0, 8);
    }

    static boolean load() {
        try {
            Path out = Files.createTempDirectory("orders-check");
            int rc = ToolProvider.getSystemJavaCompiler().run(null, null, System.err, "-d", out.toString(),
                    "OrderHistoryService.java");
            if (rc != 0) {
                System.out.println("OrderHistoryService.java does not compile (errors above)");
                return false;
            }
            ClassLoader l = new URLClassLoader(new URL[]{out.toUri().toURL()});
            service = l.loadClass("OrderHistoryService");
            db = l.loadClass("OrderHistoryService$Db");
            customer = l.loadClass("OrderHistoryService$Customer");
            order = l.loadClass("OrderHistoryService$Order");
            item = l.loadClass("OrderHistoryService$Item");
            customerM = service.getDeclaredMethod("customer", long.class);
            cachedM = service.getDeclaredMethod("cachedCustomers");
            pageM = service.getDeclaredMethod("page", long.class, int.class, int.class);
            for (Method m : new Method[]{customerM, cachedM, pageM}) m.setAccessible(true);
            return true;
        } catch (Exception e) {
            System.out.println("OrderHistoryService.java does not load: " + e);
            return false;
        }
    }

    interface Fix {
        boolean run() throws Exception;
    }

    public static void main(String[] args) throws Exception {
        if (!Files.exists(Path.of("OrderHistoryService.java"))) {
            System.out.println("Run it from the repository folder: java check/Check.java");
            return;
        }
        boolean loaded = load();
        String[] labels = {"Fix 1 Memory: at most 1,000 customers cached, recent ones kept",
                "Fix 2 Slow page: at most 2 database queries per page",
                "Fix 3 Pages: every order exactly once, 20 per page"};
        Fix[] fixes = {Check::checkCache, Check::checkQueries, Check::checkPages};
        int passed = 0;
        for (int i = 0; i < fixes.length; i++) {
            String mark;
            try {
                boolean ok = loaded && fixes[i].run();
                mark = ok ? "pass" : "-";
                if (ok) passed++;
            } catch (Exception e) {
                Throwable t = e.getCause() != null ? e.getCause() : e;
                mark = "error (" + t.getClass().getSimpleName() + ")";
            }
            System.out.println(labels[i] + ": " + mark);
        }
        System.out.println("Fixes working: " + passed + "/3");
        System.out.println("Check file " + digest("check/Check.java"));
    }
}
