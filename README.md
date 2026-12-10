# Fix the "My orders" service

`OrderHistoryService.java` is the backend of the "My orders" page: the customer's name at the top, then their
orders, newest first, 20 per page. It talks to the orders database through the `Db` interface; each call is one
query. A small demo with an in-memory database is at the bottom of the file.

Run it from this folder:

```
java OrderHistoryService.java
```

Java 17 or newer (a JDK), nothing else to install: no Maven or Gradle. You may use your usual AI tool; we will
watch how you use it. Please think out loud.

## Your task: 8 minutes

Operations reports **3 problems** in production. Fix each one in `OrderHistoryService.java`.
They are independent: you can fix them in any order.

1. **Memory keeps growing until the service restarts.** The customer cache never forgets anyone. Keep at most
   `CACHE_MAX` (1,000) customers; when it is full, forget the customer used least recently.
2. **The page is slow.** Loading one page of 20 orders makes 21 database queries. A page must make at most
   2 queries (the `Db` interface already has what you need), and each order must still show its own items.
3. **Page 1 repeats the last order of page 0.** Across pages, every order must appear exactly once, newest
   first, 20 per page.

If one problem takes you more than 3 minutes, move on to the next.

At 8 minutes we stop. Then run, from this folder:

```
java check/Check.java
```

It shows which fixes work. Do not edit the `check` folder.
