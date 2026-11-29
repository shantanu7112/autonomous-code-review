import { test, expect } from "@playwright/test";

test.describe("Frontend Full-Stack Smoke Test (Section 6.6.3)", () => {
  test("Frontend at localhost:3000 shows all four components UP", async ({ page }) => {
    // Navigate to the frontend overview page
    await page.goto("/");

    // Verify main landmarks and headings
    await expect(page.getByRole("heading", { name: "System Overview" })).toBeVisible({ timeout: 10000 });

    // Assert all 4 component cards exist
    await expect(page.getByRole("article", { name: "Backend status" })).toBeVisible();
    await expect(page.getByRole("article", { name: "Database status" })).toBeVisible();
    await expect(page.getByRole("article", { name: "Redis status" })).toBeVisible();
    await expect(page.getByRole("article", { name: "AI Agent status" })).toBeVisible();

    // Assert each card has an 'UP' status badge
    const upBadges = page.locator("article span:text('UP')");
    await expect(upBadges).toHaveCount(4);
  });

  test("Unknown route renders accessible 404 page", async ({ page }) => {
    await page.goto("/unknown-page-path");
    await expect(page.getByRole("heading", { name: "404 - Page Not Found" })).toBeVisible();
    await expect(page.getByRole("link", { name: "Return to Overview" })).toBeVisible();
  });
});
