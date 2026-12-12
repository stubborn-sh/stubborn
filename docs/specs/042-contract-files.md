# Feature 42: Contract Files

## What

The broker stores the files a contract references relative to itself, next to the contracts of an
application version:

- `bodyFromFile` and `bodyFromFileAsBytes` (request, response and output message bodies)
- `fileContentFromFileAsBytes` (multipart parts)
- `metadata.kafka.avro.schemaFromFile` (the Avro schema of a Kafka message)

The publishers upload them with the contracts, and the stub downloaders write them back next to the
contracts, so a stub served from the broker resolves its files exactly as it does on disk.

## Why

- A contract that keeps its payload or its `.avsc` next to itself used to lose that file on the way
  through the broker: the JS publisher left referenced files out, the JVM publisher published `.json`
  payloads as if they were contracts, and neither uploaded an `.avsc`. A stub downloaded from the
  broker then failed to resolve the file.
- `schemaFromFile` lets an Avro contract carry its schema without the schema being on the consumer's
  classpath; that only works through the broker if the schema travels with the contract.

## How It Works

1. The publisher scans the YAML contracts for the keys above (block-style YAML, line by line).
   The JVM publisher reads the keys from the contract specification: every field annotated with
   `@FileKey` (`sh.stubborn.contract.spec.FileKey`) in `YamlContract` and in the contract metadata
   classes on its classpath, so a key added to the specification needs no publisher change. The JS
   publisher keeps its own list of the same keys.
2. Each referenced file is uploaded once per version, under its path relative to the root of the
   published contracts: the JVM publisher publishes contracts by bare file name, so the path is the
   reference as written (`avro/Book.avsc`); the JS publisher keeps the contract's directory, so the
   path is `<contract dir>/<reference>` (`orders/avro/Book.avsc`).
3. A referenced file is never published as a contract itself.
4. The stub downloader fetches every page of the version's files and writes each under its contracts
   directory **before** converting the contracts, so `bodyFromFile` and `schemaFromFile` resolve
   during conversion.

## API Endpoints

```
POST   /api/v1/applications/{name}/versions/{version}/files           -> 201 + Location
GET    /api/v1/applications/{name}/versions/{version}/files           -> 200 (paginated)
GET    /api/v1/applications/{name}/versions/{version}/files/{path...}  -> 200
DELETE /api/v1/applications/{name}/versions/{version}/files/{path...}  -> 204
```

`{path...}` keeps its `/` separators (e.g. `.../files/avro/Book.avsc`).

### Request (POST)

```json
{ "path": "avro/Book.avsc", "content": "<base64 of the file's bytes>", "branch": "main" }
```

### Response

```json
{
  "id": "…", "version": "1.0.0", "path": "avro/Book.avsc",
  "content": "<base64>", "contentHash": "<sha-256 hex of the bytes>",
  "branch": null, "createdAt": "…"
}
```

Content is always Base64, so text and binary files travel the same way.

## Business Rules

- The application must exist; the version follows the contract version rules.
- `path` is a plain relative path: `/`-separated, no empty, `.` or `..` segments, no leading `/`, no
  `\`, `:` or control characters, at most 512 characters.
- Content must not be empty and must not exceed 1 MiB once decoded.
- A path is unique within an application version; files are immutable (delete and re-upload to
  change one).
- The JVM publisher fails before publishing anything when a referenced file is missing, points
  outside the contract's own directory (it publishes contracts by bare file name, so `../` cannot be
  represented), or two contracts reference different files under the same path.
- The JS publisher keeps each contract's directory, so a reference may climb (`../shared.json`) as long
  as it stays inside the contracts root. A contract with a missing or escaping reference is reported
  as an error and not published; the other contracts still publish.
- Stub downloaders ignore any path that would resolve outside their contracts directory, and treat a
  broker without this endpoint (404) as having no files.

## Error Cases

- Application not found: 404 with `APPLICATION_NOT_FOUND`
- Invalid path, version, Base64 or size: 400 with `VALIDATION_ERROR`
- Path already exists for the version: 409 with `CONTRACT_FILE_ALREADY_EXISTS`
- File not found: 404 with `CONTRACT_FILE_NOT_FOUND`

## Acceptance Criteria

- Given a contract `book-returned.yaml` with `schemaFromFile: avro/Book.avsc` and the schema next to it
  When the JVM publisher publishes the directory
  Then the contract is published as `book-returned` and the schema is uploaded as `avro/Book.avsc`

- Given a published file `avro/Book.avsc` for `order-service` version `1.0.0`
  When I upload a file with the same path for that version
  Then I receive 409 Conflict and the publisher counts it as skipped

- Given a version whose contract uses `bodyFromFile: payloads/order.json` and whose files include it
  When the stub downloader downloads the version
  Then `payloads/order.json` is written next to the contract and the WireMock mapping carries its body

- Given a file whose path is `../../escaped.txt`
  When the stub downloader downloads the version
  Then nothing is written outside its contracts directory
