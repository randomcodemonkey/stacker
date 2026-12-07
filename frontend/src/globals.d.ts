export {};

declare global {
  interface Window {
    aurora?: {
      toast: (
        message: string,
        options?: { variant?: string; title?: string; timeout?: number; icon?: boolean },
      ) => HTMLElement;
      typeahead?: (element: Element) => unknown;
      typeaheadLoad?: (url: string, options?: Record<string, unknown>) => Promise<unknown>;
    };
  }
}
