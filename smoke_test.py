#!/usr/bin/env python3
"""Tests the running service over HTTP, the way a client would use it.

    ./start.sh
    python3 smoke_test.py [http://localhost:8080]

Needs a Google key in .env. Each run makes about 10 Google calls and leaves its test orders behind.
"""
import http.client
import json
import sys
import threading
import time
from urllib.parse import urlsplit

HOST = urlsplit(sys.argv[1] if len(sys.argv) > 1 else "http://localhost:8080").netloc
RACES, CLIENTS = 5, 50

A, B = ["22.3193", "114.1694"], ["22.2783", "114.1747"]
ORDER = {"origin": A, "destination": B}
TAKE = {"status": "TAKEN"}

results = []


def check(name, got, want):
    ok = got == want
    results.append(ok)
    print(f"  {'PASS' if ok else 'FAIL'}  {name}" + ("" if ok else f"\n        got  {got}\n        want {want}"))


def send(method, path, body=None, **headers):
    """Returns the status and the JSON body. Strings are sent as they are."""
    connection = http.client.HTTPConnection(HOST, timeout=20)
    data = body if body is None or isinstance(body, str) else json.dumps(body)
    connection.request(method, path, data, {"Content-Type": "application/json"} | headers)
    return read(connection)


def read(connection):
    response = connection.getresponse()
    text = response.read().decode()
    connection.close()
    kind = response.headers.get_content_type()
    return response.status, json.loads(text) if kind == "application/json" else f"not JSON: {kind}"


def is_error(name, answer, status):
    """An error has the right status and exactly one key, "error", with a message."""
    code, body = answer
    check(f"{name} -> {status}", (code, "an error" if is_error_body(body) else body), (status, "an error"))


def is_error_body(body):
    return isinstance(body, dict) and list(body) == ["error"] and isinstance(body["error"], str) and body["error"].strip() != ""


def place():
    status, order = send("POST", "/orders", ORDER)
    if status != 200:
        sys.exit(f"Cannot place an order: {status} {order}\nIs GOOGLE_MAPS_API_KEY set in .env?")
    return order


def all_orders():
    orders, page = [], 1
    while True:
        status, batch = send("GET", f"/orders?page={page}&limit=1000")
        if status != 200:
            sys.exit(f"Cannot list orders: {status} {batch}")
        if not batch:
            return orders
        if orders and batch[0]["id"] <= orders[-1]["id"]:
            sys.exit(f"Page {page} repeats earlier orders")
        orders += batch
        page += 1


def status_of(order_id):
    return next(o["status"] for o in all_orders() if o["id"] == order_id)


def race(order_id):
    """All clients connect first, then send at the same moment."""
    barrier, answers = threading.Barrier(CLIENTS), []

    def client():
        connection = http.client.HTTPConnection(HOST, timeout=20)
        connection.connect()
        barrier.wait(20)
        start = time.perf_counter()
        connection.request("PATCH", f"/orders/{order_id}", json.dumps(TAKE), {"Content-Type": "application/json"})
        status, body = read(connection)
        right_body = body == {"status": "SUCCESS"} if status == 200 else is_error_body(body)
        answers.append((status if right_body else f"{status} {body}", start, time.perf_counter()))

    threads = [threading.Thread(target=client) for _ in range(CLIENTS)]
    [t.start() for t in threads]
    [t.join() for t in threads]
    codes = [a[0] for a in answers]
    at_once = max(sum(s <= t < e for _, s, e in answers) for _, t, _ in answers) if answers else 0
    return {c: codes.count(c) for c in set(codes)}, at_once


started = time.time()

print("\n1. Place an order")
first, second = place(), place()
check("answer has exactly id, distance, status", set(first), {"id", "distance", "status"})
check("id and distance are integers", (type(first["id"]), type(first["distance"])), (int, int))
check("driving distance is realistic (3 to 30 km)", 3_000 < first["distance"] < 30_000, True)
check("new order is UNASSIGNED", first["status"], "UNASSIGNED")
check("each order gets its own id", first["id"] != second["id"], True)
is_error("no driving route (Atlantic Ocean)", send("POST", "/orders", {"origin": ["0", "-30"], "destination": B}), 422)

print("\n2. Reject bad input and save nothing")
before = all_orders()
for name, origin in {
    "numbers instead of strings": [22.3193, 114.1694],
    "one coordinate": ["22.3193"],
    "three coordinates": ["22.3193", "114.1694", "0"],
    "not a number": ["abc", "114.1694"],
    "empty string": ["", "114.1694"],
    "null": [None, "114.1694"],
    "latitude above 90": ["90.1", "114.1694"],
    "longitude below -180": ["22.3193", "-180.1"],
}.items():
    is_error(name, send("POST", "/orders", {"origin": origin, "destination": B}), 400)
check("the message says which value is wrong", send("POST", "/orders", {"origin": A, "destination": ["22.2783", 114.1747]}),
      (400, {"error": "destination[1] has the wrong type"}))
is_error("missing destination", send("POST", "/orders", {"origin": A}), 400)
is_error("broken JSON", send("POST", "/orders", "{"), 400)
check("no order was saved", all_orders(), before)

print("\n3. Take an order")
is_error("wrong status value", send("PATCH", f"/orders/{first['id']}", {"status": "DONE"}), 400)
is_error("client does not accept JSON", send("PATCH", f"/orders/{first['id']}", TAKE, Accept="text/plain"), 406)
check("order is still UNASSIGNED after those", status_of(first["id"]), "UNASSIGNED")
check("take it", send("PATCH", f"/orders/{first['id']}", TAKE), (200, {"status": "SUCCESS"}))
check("list shows it as TAKEN", status_of(first["id"]), "TAKEN")
is_error("take it again", send("PATCH", f"/orders/{first['id']}", TAKE), 409)
check("the other order is untouched", status_of(second["id"]), "UNASSIGNED")
is_error("unknown order", send("PATCH", "/orders/9223372036854775807", TAKE), 404)
is_error("id is not a number", send("PATCH", "/orders/abc", TAKE), 400)

print(f"\n4. Race: {CLIENTS} clients take the same order at the same moment, {RACES} times")
for n in range(1, RACES + 1):
    order_id = place()["id"]
    codes, at_once = race(order_id)
    check(f"race {n}: one 200, {CLIENTS - 1} get 409 (up to {at_once} requests open at once)", codes, {200: 1, 409: CLIENTS - 1})
    check(f"race {n}: the order ends as TAKEN", status_of(order_id), "TAKEN")

print("\n5. List orders")
ids = [o["id"] for o in all_orders()]
check("ordered by id, no duplicates", ids, sorted(set(ids)))
pages = [send("GET", f"/orders?page={p}&limit=2")[1] for p in (1, 2)]
check("pages 1 and 2 of 2 equal one page of 4", pages[0] + pages[1], send("GET", "/orders?page=1&limit=4")[1])
check("page after the end is []", send("GET", "/orders?page=1000000&limit=1000"), (200, []))
for query in ("page=0&limit=10", "page=-1&limit=10", "page=abc&limit=10", "page=1.5&limit=10",
              "page=1&limit=0", "page=1&limit=1001", "page=1", "limit=10"):
    is_error(query, send("GET", f"/orders?{query}"), 400)

print("\n6. Wrong requests")
for path in ("/orders/%zz", "/orders?page=1&limit={x}", '/orders?page="a"&limit=1'):
    is_error(f"malformed: {path}", send("GET", path), 400)
is_error("unknown path", send("GET", "/unknown"), 404)
is_error("wrong method", send("DELETE", "/orders"), 405)
is_error("body is not JSON", send("POST", "/orders", "a=b", **{"Content-Type": "text/plain"}), 415)

failed = results.count(False)
print(f"\n{len(results) - failed} passed, {failed} failed in {time.time() - started:.1f}s")
sys.exit(1 if failed else 0)
