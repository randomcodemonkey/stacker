import { useEffect, useState } from 'react';
import type { ReactNode } from 'react';
import { Modal } from './Modal';

interface ConfirmProps {
  open: boolean;
  title: string;
  children: ReactNode;
  confirmLabel?: string;
  busy?: boolean;
  /** Confirm in the danger style; false renders a normal action button. */
  dangerous?: boolean;
  /** Text of a checkbox that has to be ticked before the action can be confirmed. */
  checkbox?: ReactNode;
  onConfirm: () => void;
  onClose: () => void;
}

/** A confirmation dialog, optionally behind an extra checkbox. */
export function Confirm({
  open,
  title,
  children,
  confirmLabel = 'Remove',
  busy = false,
  dangerous = true,
  checkbox,
  onConfirm,
  onClose,
}: ConfirmProps) {
  const [checked, setChecked] = useState(false);

  useEffect(() => {
    if (!open) {
      setChecked(false);
    }
  }, [open]);

  return (
    <Modal
      open={open}
      title={title}
      onClose={onClose}
      footer={
        <>
          <button className="btn" onClick={onClose}>
            Cancel
          </button>
          <button
            className={dangerous ? 'btn btn-danger' : 'btn btn-primary'}
            onClick={onConfirm}
            disabled={busy || (checkbox !== undefined && !checked)}
          >
            {busy ? 'Working...' : confirmLabel}
          </button>
        </>
      }
    >
      {children}
      {checkbox !== undefined && (
        <label className="checkbox-row">
          <input
            type="checkbox"
            checked={checked}
            onChange={(event) => setChecked(event.target.checked)}
          />
          {checkbox}
        </label>
      )}
    </Modal>
  );
}
