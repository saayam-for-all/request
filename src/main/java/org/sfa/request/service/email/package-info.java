/**
 * Volunteer emails for the matching workflow (issue #94).
 *
 * <h2>Switched off</h2>
 * Emails are off until {@code VOLUNTEER_EMAILS_ENABLED=true}. Do not turn them on before:
 * <ul>
 *   <li>AWS SES is ready: a verified sender in {@code AWS_SES_SENDER_EMAIL}, production access (out of
 *       the SES sandbox), and {@code ses:SendEmail} for the NotifyVolunteers Lambda. Access is
 *       request#88 row 11 (Pradnya); who sets up SES itself is still to be confirmed.</li>
 *   <li>Row 17 (Sathvik), row 21 and row 22 (Sai Surya Prasanth), below.</li>
 * </ul>
 * Website alerts do not depend on any of this.
 *
 * <h2>Plug-in points</h2>
 * Each row replaces one small piece without editing {@link VolunteerEmailServiceImpl}. Write a
 * {@code @Component} that implements the interface, and the default in {@link VolunteerEmailDefaults}
 * steps aside.
 * <table>
 *   <tr><th>Interface</th><th>Default</th><th>Replaced by</th></tr>
 *   <tr><td>{@link VolunteerEmailPolicy}</td><td>Email anyone with an address</td>
 *       <td>Row 22: the volunteer's channel preferences</td></tr>
 *   <tr><td>{@link VolunteerEmailContent}</td><td>Plain text with subject, category and request ID</td>
 *       <td>Row 21: link, request ID and category in a proper email</td></tr>
 *   <tr><td>{@link VolunteerEmailFailureHandler}</td><td>Log, skip that volunteer, keep going</td>
 *       <td>Row 17: also record the volunteer so a steward can check their details</td></tr>
 * </table>
 */
package org.sfa.request.service.email;
