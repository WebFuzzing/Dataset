# menu-api

A REST API for a restaurant menu: categories, dishes, their pictures and the currencies they
are priced in.

- **File uploads** with `multipart/form-data`: pictures of a dish, category icons, allergen
  sheets in PDF, and bulk import of dishes from CSV. Every reason for refusing a file has a
  clear status code and message.
- **Partial updates** with JSON Patch (RFC 6902) on categories, dishes and pictures.

The database starts **seeded** with a sample menu, so a freshly started instance has data to
work with. The data model and the sample menu come from
[chayxana/Restaurant-App](https://github.com/chayxana/Restaurant-App).

## Build and run

Java 21 and Maven are required.

```bash
mvn clean package
java -jar target/menu-api-exec.jar
```

The app listens on port 8080; `--server.port=0` picks an ephemeral one. Everything is
stored in an in-memory H2 database created at startup and dropped at shutdown, and the H2
console is disabled. **Uploads are held in that database too, not on disk**, so they die with
the process like everything else and nothing is ever left to clean up — see
[Where the uploads go](#where-the-uploads-go-and-why-the-store-is-bounded).

`openapi.json` in the repository root is the generated schema, so it can be read without
starting the API. Regenerate it after changing any endpoint:

```bash
curl http://localhost:8080/v3/api-docs > openapi.json
```

Swagger UI is at `/swagger-ui.html`, and `/` redirects there.

## Endpoints

| Method | Path | Responses |
|---|---|---|
| `GET` | `/api/v1/Categories` | 200 |
| `POST` | `/api/v1/Categories` | 201 + `Location`, 400 |
| `GET` | `/api/v1/Categories/{id}` | 200, 404 |
| `PUT` | `/api/v1/Categories/{id}` | 200, 400, 404 |
| `PATCH` | `/api/v1/Categories/{id}` | 200, 400, 403, 404, 409, 422 |
| `DELETE` | `/api/v1/Categories/{id}` | 204, 404 |
| `POST` | `/api/v1/Categories/{id}/icon` | 200, 400, 403, 404, 413, 415, 422 |
| `GET` | `/api/v1/Currency` | 200 |
| `GET` | `/api/v1/Currency/{code}` | 200, 404 |
| `GET` | `/api/v1/Foods?count=&skip=` | 200, 400 |
| `POST` | `/api/v1/Foods` | 201 + `Location`, 400 |
| `GET` | `/api/v1/Foods/{id}` | 200, 404 |
| `PUT` | `/api/v1/Foods/{id}` | 200, 304, 400, 404, 409 |
| `PATCH` | `/api/v1/Foods/{id}` | 200, 400, 403, 404, 409, 422 |
| `DELETE` | `/api/v1/Foods/{id}` | 204, 404 |
| `POST` | `/api/v1/Foods/UploadFoodImage` | 200, 400, 403, 404, 409, 413, 415, 422 |
| `POST` | `/api/v1/Foods/{id}/picture` | 201, 400, 403, 404, 413, 415, 422 |
| `POST` | `/api/v1/Foods/{id}/pictures/batch` | 200, 400, 403, 404, 409, 413, 415, 422 |
| `POST` | `/api/v1/Foods/import` | 200, 400, 403, 409, 413, 415, 422 |
| `POST` | `/api/v1/Foods/{id}/allergens` | 200, 400, 403, 404, 413, 415, 422 |
| `GET` | `/api/v1/FoodPictures/{id}` | 200, 404 |
| `PATCH` | `/api/v1/FoodPictures/{id}` | 200, 400, 403, 404, 409, 422 |
| `DELETE` | `/api/v1/FoodPictures/{id}` | 204, 404 |
| `PUT` | `/api/v1/FoodPictures/{id}/content` | 200, 400, 403, 404, 413, 415, 422 |
| `GET` | `/Info` | 200 (`text/plain`) |

Every path also answers `405` to a method it does not have and `415` to a body in a media
type it does not take. No operation documents a `500`: one only appears when something goes
wrong that the API does not handle, so any `500` is a bug.

That is the whole of `openapi.json`. One further route is not in it: `GET /` is a redirect
to the Swagger UI, not an operation.

## The multipart endpoints

| # | Endpoint | What it takes |
|---|---|---|
| 1 | `POST /Foods/UploadFoodImage` | Several image files (`files`) and the id of their dish (`foodId`). |
| 2 | `POST /Foods/{id}/picture` | One image file, with an optional caption and display order. |
| 3 | `POST /Foods/{id}/pictures/batch` | Several image files next to a `metadata` part sent as `application/json`. |
| 4 | `POST /Categories/{id}/icon` | A PNG file, with an optional color. |
| 5 | `POST /Foods/import` | A `text/csv` file and a boolean `dryRun`. |
| 6 | `PUT /FoodPictures/{id}/content` | One image file that replaces the stored one. |
| 7 | `POST /Foods/{id}/allergens` | A PDF file. |

Every file part declares its content type in the schema's `encoding` block. The four image
endpoints that take any image (1, 2, 3 and 6) list the accepted types,
`image/jpeg, image/png, image/gif, image/webp`; endpoints 4, 5 and 7 pin a single one. A
client that reads `encoding` knows what kind of file each part has to carry.

Endpoint 3 refuses a request whose caption count does not match its file count. With
`dryRun=true`, endpoint 5 parses and checks the CSV but stores nothing.

### The validation table

In `FileValidationService`. The whole table applies to the five image endpoints (1, 2, 3, 4
and 6; the icon also pins `image/png` first). The import and the allergen sheet keep the
rules about the `filename` and the size, and replace the extension and signature checks with
their own: `.csv` with `text/csv`, and `.pdf` with the `%PDF-` header and the `%%EOF` trailer.

| Check | Answer |
|---|---|
| A required part is absent | 400 |
| The part carries no `filename`, so it arrived as a form field | 400, with a message saying exactly that |
| Extension outside `.jpg .jpeg .png .gif .webp` (this is what catches `shell.png.jsp`) | 415 |
| Double extension, as in `shell.jsp.png` | 415 |
| A path in the `filename`: `../`, `..\`, or absolute | 403 |
| A control character or null byte in the `filename` | 400 |
| A `filename` longer than 255 characters | 400 |
| A part content type outside the image list | 415 |
| Magic bytes that do not match the declared extension | 422 |
| An empty file | 400 |
| A file larger than 5 MB | 413 |
| More than 10 files in one request | 413 |
| The same `filename` twice in one request | 409 |

The container's own limits are set deliberately high (`10MB` per file, `50MB` per
request) so that a refusal carries a specific message rather than one opaque container
error covering everything.

Nothing a client sends is ever used to build a path. A traversing `filename` is refused
**and** the stored name is safe by construction: files land under
`{timestamp}_{uuid}_{sanitised original}`, and the name the client chose survives only as
a column.

### Where the uploads go, and why the store is bounded

**An accepted upload becomes a row in the in-memory database, not a file on disk.** It
therefore lives exactly as long as the process: a restart is a clean slate, and there is
never anything left over to sweep up. A refused upload stores nothing at all — validation
runs before a byte is kept, so the `422` an upload gets for lying about its magic bytes
costs nothing.

Since the bytes sit in the heap, the store is bounded by configuration:

| Setting | Default | What it does |
|---|---|---|
| `menu.pictures.max-files` | 200 | Past this, the oldest upload goes |
| `menu.pictures.max-bytes` | 32 MB | Past this, the same |
| `menu.pictures.max-per-food` | 25 | Past this, a dish loses its oldest picture — row and bytes together |
| `spring.servlet.multipart.file-size-threshold` | 1 MB | Spring Boot defaults this to `0`, which spools *every* file part to the container temp directory before the application sees it, including parts about to be refused. With the application writing nothing itself, this is the only thing that still could. |

There is no storage path to configure.

The per-dish limit also keeps `GET /Foods` from growing with every picture ever uploaded.

`pictures[]` comes back oldest first, which is also what decides who goes. The ordering key
is a counter rather than a timestamp: a clock resolves to the millisecond on some platforms,
two uploads in the same millisecond tie, and the tie then falls to a random id. It is an
internal column — no DTO carries it, so `openapi.json` does not mention it and no patch can
reach it.

The store **evicts rather than refuses**. A refusal would depend on how much had already been
uploaded, so the same request could get different answers. A picture row whose bytes have been
evicted still reads back normally, because the API does not serve those bytes back; the seeded
pictures have no bytes stored either.

## JSON Patch

`Category`, `Food` and `FoodPicture` take `application/json-patch+json`:

```http
PATCH /api/v1/Foods/{id}
Content-Type: application/json-patch+json

[
  { "op": "replace", "path": "/price", "value": 12.5 },
  { "op": "test",    "path": "/currency", "value": "USD" },
  { "op": "remove",  "path": "/description" }
]
```

The answer is `200` with the whole patched entity. The schema declares `op` as an **enum** and
gives real field names as `path` examples.

| Situation | Answer |
|---|---|
| The entity does not exist | 404 |
| The body is not an array, or is an empty one | 400 |
| An `op` nobody has heard of | 400 |
| A malformed `path`: no leading `/`, or an invalid `~` escape | 400 |
| `move` or `copy` without a `from`, or `add`/`replace`/`test` without a `value` | 400 |
| A type that no longer fits once the patch is applied | 400 |
| Reaching for `/id`, or for a derived field such as `/pictures` or `/category` | 403 |
| `replace` or `remove` naming a field the document does not have | 409 |
| A `test` that fails | 409 |
| A `categoryId` that names nothing | 409 |
| A negative price, a blank name, or an unknown currency code | 422 |

The same mistake can land on a different code depending on how it got there, and that is
deliberate: an unknown `categoryId` is a `400` on `POST /Foods`, where it is part of a
malformed request, and a `409` through `PATCH`, where the request was fine and only
disagrees with what is stored.

## Tests

```bash
mvn test
```

133 tests: integration tests over `MockMvc` with at least one per row of both tables above,
plus `FileStorageServiceTest`, which drives the storage budget directly rather than through
thousands of requests. They are the safety net and they also document the contract.

## Layout

```
src/main/java/org/menu/api/
  config/       OpenApiConfig, JacksonConfig, WebConfig, MultipartConfig
  controller/   the five controllers, ApiExceptionHandler, MultipartParts
  domain/       Category, Food, FoodPicture              (JPA entities)
  dto/          what the API speaks, including the form/ classes that carry
                the multipart schemas
  mapper/       ModelsMapper
  repository/   Spring Data JPA
  service/      the business rules, the file rules, the patch rules, the seed
src/main/resources/setup/                                (categories.csv, dishes.csv)
```
