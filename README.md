# Junnar Tourist Guide — Backend

REST API for Junnar Tourist Guide, a tourism app for Junnar, Maharashtra. Built with Spring Boot + MongoDB.

Frontend: [Junnar_tourist_guide_frontend](https://github.com/saipardeshi/Junnar_tourist_guide_frontend) · Live: https://junnar-tourist-guide-frontend.vercel.app

## Tech Stack

- Java 17, Spring Boot 3.2.5
- MongoDB (Spring Data MongoDB, Atlas)
- Spring Security + JWT (jjwt), BCrypt password hashing
- Bean Validation for request bodies
- JUnit 5, Mockito, MockMvc · GitHub Actions CI
- Lombok, Maven, Docker

## Getting Started

1. Copy `.env.example` to `.env` (git-ignored) and fill it in:

   | Variable | Needed | Purpose |
   |---|---|---|
   | `MONGODB_URI` | yes | MongoDB Atlas connection string |
   | `JWT_SECRET` | yes | Signs login tokens. 32+ random characters, e.g. `openssl rand -base64 48` |
   | `ADMIN_PASSWORD` | recommended | Creates `admin@junnar.com`, or changes its password, at startup |
   | `WEATHER_API_KEY` | optional | OpenWeatherMap key for `/api/weather` |
   | `GOOGLE_PLACES_API_KEY` | optional | Live Google Maps ratings, photos and hours for hotels |

   `application.properties` is committed and only reads these variables, so never put a secret in it. On Render, set the same variables in the service's Environment settings.
2. Run: `./mvnw spring-boot:run` (Windows: `mvnw.cmd spring-boot:run`). API at `http://localhost:8080/api`
3. Health check: `GET /health`

Docker:

```bash
docker build -t junnar-tourist-guide-backend .
docker run -p 8080:8080 --env-file .env junnar-tourist-guide-backend
```

## Startup Data

- **Places** come from `src/main/resources/seed/places.json`. Only places missing from the database (matched by name) are added; nothing is deleted, so places added or edited in the admin panel survive restarts.
- **Hotels** come from `src/main/resources/seed/hotels.json`. They are seeded into an empty collection (or in place of the old placeholder hotels); hotels added or edited later are left alone.
- **Admin**: `admin@junnar.com` is created, or its password updated, from `ADMIN_PASSWORD`.
- **Indexes**: `spring.data.mongodb.auto-index-creation=true` creates the indexes declared in the models, including the unique index on user emails.

## Features

- Register / login with JWT, role-based access (`USER` / `ADMIN`); one account per email (case-insensitive, unique index)
- Request validation with readable `{"error": "..."}` messages
- Places: list, detail, category filter, name search
- Reviews with per-place rating stats
- Hotels: filter by type, hide with `available: false`, optional live Google Maps details (the key stays on the server)
- Events (filter by month / tag)
- Saved itineraries per user
- User profile and favourite places
- Contact form (messages readable by admins)
- Weather proxy, so the OpenWeatherMap key never reaches the browser
- Admin APIs: stats, users, contact messages, manage places / events / reviews / hotels
- CORS for local dev (`localhost:5173`) and the deployed frontend

## API Notes

Base URL: `/api` (the health check is `/health`)

| Area | Endpoints |
|---|---|
| Auth | `POST /auth/register`, `POST /auth/login` |
| Places | `GET /places`, `/places/{id}`, `/places/category/{category}`, `/places/search?name=` |
| Hotels | `GET /hotels`, `/hotels/{id}`, `/hotels/type/{type}`, `/hotels/photo?name=`; admin: `POST /hotels`, `PUT /hotels/{id}` (changes only the fields sent), `DELETE /hotels/{id}` |
| Events | `GET /events`, `/events/{id}`, `/events/month/{month}`, `/events/tag/{tag}` |
| Reviews | `GET /reviews/place/{placeId}`, `/reviews/stats/{placeId}`; `POST /reviews`; `DELETE /reviews/{id}` |
| Itineraries | `GET / POST /itineraries`, `DELETE /itineraries/{id}` |
| User | `GET / PUT /user/profile`, `GET /user/favourites`, `POST /user/favourites/{placeId}` |
| Contact | `POST /contact` |
| Weather | `GET /weather` |
| Admin | `GET /admin/stats`, `/admin/users`, `/admin/contacts`; `POST / PUT / DELETE /admin/places`; `POST / DELETE /admin/events`; `DELETE /admin/reviews/{id}`; `POST /admin/make-admin/{userId}` |

Send the token as `Authorization: Bearer <token>` for protected routes.

## Tests and CI

- `mvn test` runs 71 tests: request validation, auth and access rules, hotels, the Google Places client, the weather proxy and the seed data. Repositories are mocked, so no database is needed.
- One more test, `TouristGuideApplicationTests`, starts the whole app and needs MongoDB on `localhost:27017`. Locally you can skip it: `mvn test "-Dtest=!TouristGuideApplicationTests"`.
- GitHub Actions runs `mvn verify` on every push to `main` and every pull request, with a MongoDB service container, so all 72 tests run there.

## Known Gaps

- No refresh tokens; a login lasts 24 hours (`JWT_EXPIRATION`)
- `/api/weather` answers 503 until `WEATHER_API_KEY` is set
- Hotels show Google ratings and photos only once `GOOGLE_PLACES_API_KEY` is set and each hotel has a `googlePlaceId`
- No Docker Compose
- Spring Boot 3.2.x is past community support — plan an upgrade

## Author

Sai Pardeshi — [GitHub](https://github.com/saipardeshi) · [LinkedIn](https://linkedin.com/in/sai-pardeshi)
