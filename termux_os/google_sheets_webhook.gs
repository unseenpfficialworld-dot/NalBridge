// Paste this in Google Sheets -> Extensions -> Apps Script -> Deploy as Web App
// Gives your Termux OS 0.3-second background logging with ZERO screen tapping!
function doPost(e) {
  var sheet = SpreadsheetApp.getActiveSpreadsheet().getActiveSheet();
  if (sheet.getLastRow() === 0) {
    sheet.appendRow(["Timestamp", "AI App", "Task Type", "Elapsed (s)", "Prompt", "Response Preview"]);
  }
  var data = JSON.parse(e.postData.contents);
  sheet.appendRow([
    data.timestamp || new Date().toISOString(),
    data.app || "",
    data.task_type || "",
    data.elapsed_sec || 0,
    data.prompt_preview || "",
    data.response_preview || ""
  ]);
  return ContentService.createTextOutput(JSON.stringify({ok: true}))
    .setMimeType(ContentService.MimeType.JSON);
}
