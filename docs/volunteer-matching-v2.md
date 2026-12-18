# Volunteer matching (issue #94)

Covers request#88 rows 1, 12, 13 and 14: choose the route, find the volunteers and save their in-app alerts.
Workflow file (draft): `src/main/resources/stepfunctions/volunteer-matching-v2.asl.json`

## Flow

1. **MatchVolunteers** picks the route and finds up to 25 volunteers.
   **ChooseRoute** then shows the route as its own path (creator leads, remote, calamity or in-person). The search
   itself already happened in MatchVolunteers, so the three search routes join again at **AnyVolunteers**.
2. The creator leads: **AssignSelfLead** saves the creator as LEAD in `volunteers_assigned`.
3. Volunteers were found: **NotifyVolunteers** saves one alert each, with `req_id` and `action_status = PENDING`.

## Decisions

| Decision | Why |
|---|---|
| Remote search runs in the request service, not the Volunteer service | The search code already exists here and is tested. Needs the lead's OK. |
| Remote: same category. In-person: within 25 km. Calamity: 2 to 5 miles | Volunteers closer than 2 miles to a calamity are probably affected too. |
| At most 25 volunteers on every route | PM decision D6. |
| Save alerts with the in-app notification code copied from `dev` | One version for everyone, so rows 17 and 18 can build on it. Emails are not connected yet. |
| Emails are built in, switched off (`VOLUNTEER_EMAILS_ENABLED`), with three plug-ins | Rows 17, 21 and 22 each replace one plug-in in `org.sfa.request.service.email` without editing the rest. Emails go out only after the website alerts are saved, and an email problem never fails the step. Needs AWS SES first (row 11 for access). |

## Left to other rows of request#88

- In-person and calamity searches: for now they run in the database (PostGIS), with the code from Srinivas
  and issue #94. They are **to be replaced** by the AWS Location Service search (Pradnya, row 9), which should
  keep 25 km, or the 2 to 5 mile ring, nearest first. The places to change are marked in
  `VolunteerMatchServiceImpl` (`matchByProximity` and `matchCalamityRing`).
- Status changes, nobody found, and Accept to lead: rows 3, 5 and 6.
- Emails, duplicate alerts and channel preferences: rows 17, 18, 21 and 22. Until row 18 is done, the workflow does
  not retry NotifyVolunteers, because a retry could alert people twice.
- Availability and the 48-hour alert: rows 15 and 20.

## Needed before alerts work

The DB team must add `REQUEST_CREATED` to `notification_types` (missing in dev on 2026-12-15).
