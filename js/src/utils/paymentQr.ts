/** A payment request is a QR code of digits only. A plain address never is. */
export const isPaymentRequestCode = (text: string) => /^[0-9]+$/u.test(text);

const SIZE = "320";

/** Draws a QR code on white, so that a saved picture can be scanned anywhere. */
export const renderQrSvg = async (text: string): Promise<string> => {
  const { BrowserQRCodeSvgWriter } = await import("@zxing/browser");
  // Size 0 draws one unit per module, so the code fills its whole frame.
  const svg = new BrowserQRCodeSvgWriter().write(text, 0, 0);
  svg.setAttribute("width", SIZE);
  svg.setAttribute("height", SIZE);
  const paper = document.createElementNS("http://www.w3.org/2000/svg", "rect");
  paper.setAttribute("width", "100%");
  paper.setAttribute("height", "100%");
  paper.setAttribute("fill", "#ffffff");
  svg.prepend(paper);
  svg.setAttribute("shape-rendering", "crispEdges");
  return new XMLSerializer().serializeToString(svg);
};
