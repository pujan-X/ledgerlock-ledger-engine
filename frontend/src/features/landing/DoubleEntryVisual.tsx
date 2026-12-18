import { TAccountMotif } from '../../components/ledger/TAccountMotif';

const EXAMPLE_STATEMENT_ROWS = [
  {
    date: '2026-12-18 09:42',
    description: 'Transfer to Wallet B · Invoice #104',
    out: '500.00',
    in: '',
    balance: '1,000.00',
  },
  {
    date: '2026-12-18 09:10',
    description: 'Deposit · Demo settlement vault',
    out: '',
    in: '1,500.00',
    balance: '1,500.00',
  },
];

export function DoubleEntryVisual() {
  return (
    <div className="space-y-4">
      <TAccountMotif
        title="Example · Double-Entry T-Account"
        badgeText="Example"
        debits={[
          {
            accountLabel: 'Wallet A (Sender)',
            sublabel: 'a104f920····3b12',
            amountFormatted: '500.00',
          },
        ]}
        credits={[
          {
            accountLabel: 'Wallet B (Recipient)',
            sublabel: 'b882c014····9e01',
            amountFormatted: '500.00',
          },
        ]}
        totalDebitFormatted="500.00"
        totalCreditFormatted="500.00"
        balanced
        balancedSealText="Balanced: 500.00 = 500.00"
      />

      {/* Realistic Example Statement rendered as a real UI component */}
      <div className="overflow-hidden rounded-lg border border-paper-border bg-paper-card shadow-ledger dark:border-night-border dark:bg-night-surface">
        <div className="flex items-center justify-between border-b border-paper-hairline px-4 py-2.5 dark:border-night-border">
          <span className="text-[11px] font-medium uppercase tracking-[0.08em] text-ink-muted dark:text-night-muted">
            Example · Mock Statement (Wallet A)
          </span>
          <span className="font-mono text-[11px] text-ink-muted dark:text-night-muted">INR</span>
        </div>

        <div className="overflow-x-auto">
          <table className="w-full border-collapse text-left text-xs">
            <thead>
              <tr className="border-b border-paper-border bg-paper text-[11px] font-medium uppercase tracking-[0.06em] text-ink-muted dark:border-night-border dark:bg-night dark:text-night-muted">
                <th className="px-4 py-2">Date</th>
                <th className="px-4 py-2">Description</th>
                <th className="px-4 py-2 text-right">Money out</th>
                <th className="px-4 py-2 text-right">Money in</th>
                <th className="px-4 py-2 text-right">Balance</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-paper-hairline dark:divide-night-border">
              {EXAMPLE_STATEMENT_ROWS.map((row) => (
                <tr key={row.date}>
                  <td className="whitespace-nowrap px-4 py-2.5 font-mono text-[11px] text-ink-muted tabular-figures dark:text-night-muted">
                    {row.date}
                  </td>
                  <td className="px-4 py-2.5 text-ink dark:text-night-ink">{row.description}</td>
                  <td className="whitespace-nowrap px-4 py-2.5 text-right font-mono text-danger tabular-figures dark:text-red-400">
                    {row.out || '—'}
                  </td>
                  <td className="whitespace-nowrap px-4 py-2.5 text-right font-mono text-ink tabular-figures dark:text-night-ink">
                    {row.in || '—'}
                  </td>
                  <td className="whitespace-nowrap px-4 py-2.5 text-right font-mono font-semibold text-ink tabular-figures dark:text-night-ink">
                    {row.balance}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>
    </div>
  );
}
