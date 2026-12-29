# Delivery order service

A JSON API to place, take and list delivery orders. It uses Java 25, Spring Boot, MySQL and the Google Routes API.

## Start

You need Docker with Compose v2 (`docker compose`). From the root of the repository:

```bash
cp -n .env.example .env   # keeps an existing .env; then put your Google key in it
./start.sh
```

This builds the application, starts it with MySQL, creates the database table and waits until everything is healthy. The API is then at `http://localhost:8080`.

To stop it, run `docker compose down`. The orders are kept. `docker compose down -v` also **deletes all orders**.

### Google key

Set `GOOGLE_MAPS_API_KEY` in `.env`. The key's Google Cloud project must have the **Routes API** enabled; the older Distance Matrix API is not enough. After changing the key, run `./start.sh` again.

Without a key the application still starts, but placing an order returns 503.

### Database password

The MySQL root password is `root` unless you set `DB_PASSWORD` in `.env`. MySQL is not reachable from outside Docker.

Set it before the first start. MySQL stores the password with its data, so changing `DB_PASSWORD` later does not change it in an existing database.

## API

| Request | Body | Success (200) |
|---|---|---|
| `POST /orders` | `{"origin":["LAT","LNG"],"destination":["LAT","LNG"]}` | `{"id":1,"distance":7134,"status":"UNASSIGNED"}` |
| `PATCH /orders/{id}` | `{"status":"TAKEN"}` | `{"status":"SUCCESS"}` |
| `GET /orders?page=1&limit=10` | | `[{"id":1,"distance":7134,"status":"TAKEN"}]` |

- Coordinates are strings, latitude first. `distance` is the driving distance in meters.
- `page` starts at 1. `limit` is from 1 to 1000. Both are required.

```bash
# place an order and keep its id
id=$(curl -s -X POST localhost:8080/orders -H 'Content-Type: application/json' \
  -d '{"origin":["22.3193","114.1694"],"destination":["22.2783","114.1747"]}' \
  | grep -o '"id":[0-9]*' | cut -d: -f2)

curl -X PATCH "localhost:8080/orders/$id" -H 'Content-Type: application/json' \
  -d '{"status":"TAKEN"}'

curl 'localhost:8080/orders?page=1&limit=10'
```

### Errors

An error has the body `{"error":"..."}` and one of these status codes:

| Status | Meaning |
|---|---|
| 400 | Invalid JSON, coordinates, id, `page` or `limit` |
| 404 | No such order or path |
| 405, 406, 415 | Wrong method, the client does not accept JSON, or the body is not JSON |
| 409 | The order is already taken |
| 422 | Google finds no driving route |
| 500 | Unexpected failure |
| 503 | Google is unavailable or the key is missing or refused; nothing is saved |

The exception is a malformed request that never reaches the application; see [Design choices](#design-choices).

## How it works

| Package | Job |
|---|---|
| `api` | HTTP: checks the input and turns failures into status codes |
| `service` | The business steps |
| `maps` | Asks Google for the distance |
| `data` | Reads and writes MySQL |

**An order can be taken only once.** The check and the change are one SQL statement:

```sql
UPDATE orders SET status = 'TAKEN' WHERE id = ? AND status = 'UNASSIGNED'
```

When several clients take the same order at once, MySQL lets one of them change the row. The others change nothing and get 409. This also holds with several copies of the application running.

**Google is called before anything is saved**, so a failed call leaves no order behind, and a slow one does not hold a database connection.

## Design choices

**Plain SQL (Spring's `JdbcClient`) instead of JPA.** There is one table and a handful of short queries. The most important one, taking an order, depends on the exact SQL that runs, so it is better to see it in the code. JPA would need a custom update query or a version column for the same guarantee, and would add entity state to think about. It would become worth it with more tables and relations between them.

**Tomcat's own error page for malformed requests.** Tomcat, the web server inside the application, rejects requests such as `/orders/%zz` or ones with very large headers before Spring sees them. The client gets the correct 400 status, but the body is Tomcat's HTML page, not JSON. Returning JSON there needs a custom Tomcat valve, which ties the code to Tomcat's internal classes.

## Tests

You need Java 25 and Docker. No Google key is needed.

```bash
./mvnw verify
```

The unit tests use fakes. The integration tests run the application over HTTP with a real MySQL in a temporary container and a fake Google server. One of them sends 20 simultaneous requests to take the same order and expects exactly one to succeed.

To test the running service the way a client uses it, start it with a Google key and run:

```bash
python3 smoke_test.py
```

It covers every endpoint and includes 50 clients taking the same order at once. It needs Python 3.9 or newer, makes about 10 Google calls and leaves a few test orders in the database. Run it while nobody else is using the service, because it compares the list of orders before and after.
