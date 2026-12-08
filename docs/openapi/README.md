# OpenAPI specs

One file per springdoc group of `pre-registration-service`, served live at `/preregistration/v1/v3/api-docs/{group}`:

| File | Group |
|---|---|
| [`application.json`](application.json) | application, demographic, documents, login, notification, application-appointment |
| [`datasync.json`](datasync.json) | forward and reverse datasync |
| [`captcha.json`](captcha.json) | captcha validation |
| [`booking.json`](booking.json) | native `/appointment/**` booking |

`OpenApiSpecDriftTest` (`pre-registration-service`) fails the build when the controllers no longer match these files. After an intended API change, regenerate from `pre-registration/` and commit the result:

```sh
mvn -pl pre-registration-service test -Dtest=OpenApiSpecDriftTest -Dopenapi.update=true
```
